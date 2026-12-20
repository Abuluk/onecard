[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$certificateRoot = Join-Path $repoRoot '.tmp-rocketmq-secure'
$serverDirectory = Join-Path $certificateRoot 'server'
$java = (Get-Command java -ErrorAction Stop).Source
$keytool = (Get-Command keytool -ErrorAction Stop).Source
$serverCaStore = Join-Path $certificateRoot 'server-ca.p12'
$clientCaStore = Join-Path $certificateRoot 'client-ca.p12'
$serverCaAlias = 'rocketmq-server-ca'
$clientCaAlias = 'rocketmq-client-ca'
$passwordPath = Join-Path $certificateRoot 'store-password'

New-Item -ItemType Directory -Path $serverDirectory -Force | Out-Null
foreach ($service in @('account', 'transaction', 'payment', 'notification', 'access', 'device')) {
    New-Item -ItemType Directory -Path (Join-Path $certificateRoot $service) -Force | Out-Null
}

if (Test-Path -LiteralPath $passwordPath) {
    $storePassword = (Get-Content -LiteralPath $passwordPath -Raw).Trim()
} else {
    $random = [byte[]]::new(32)
    $generator = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    $generator.GetBytes($random)
    $generator.Dispose()
    $storePassword = [Convert]::ToBase64String($random).TrimEnd('=').Replace('+', '-').Replace('/', '_')
    [System.IO.File]::WriteAllText($passwordPath, $storePassword, [System.Text.UTF8Encoding]::new($false))
}

function Invoke-Keytool([string[]]$Arguments) {
    & $keytool @Arguments
    if ($LASTEXITCODE -ne 0) { throw "keytool failed with exit code $LASTEXITCODE" }
}

function New-CertificateAuthority([string]$StorePath, [string]$Alias, [string]$CommonName, [string]$ExportPath) {
    if (-not (Test-Path -LiteralPath $StorePath)) {
        Invoke-Keytool @('-genkeypair', '-alias', $Alias, '-keyalg', 'RSA', '-keysize', '3072', '-validity', '3650',
            '-dname', "CN=$CommonName", '-ext', 'BC=ca:true,pathlen:1', '-ext', 'KU=keyCertSign,cRLSign',
            '-keystore', $StorePath, '-storetype', 'PKCS12', '-storepass', $storePassword,
            '-keypass', $storePassword, '-noprompt')
    }
    if (-not (Test-Path -LiteralPath $ExportPath)) {
        Invoke-Keytool @('-exportcert', '-alias', $Alias, '-keystore', $StorePath, '-storepass', $storePassword,
            '-rfc', '-file', $ExportPath)
    }
}

function New-IssuedCertificate(
    [string]$Alias,
    [string]$Algorithm,
    [string]$KeyGroup,
    [string]$Usage,
    [string]$StorePath,
    [string]$CaStorePath,
    [string]$CaAlias,
    [string]$CaCertificatePath,
    [string]$Subject,
    [string]$SubjectAlternativeName = '') {
    $csr = Join-Path $certificateRoot "$Alias.csr"
    $signedCertificate = Join-Path $certificateRoot "$Alias.crt"
    if (-not (Test-Path -LiteralPath $StorePath)) {
        $generate = @('-genkeypair', '-alias', $Alias, '-keyalg', $Algorithm, '-validity', '3650', '-dname', $Subject,
            '-keystore', $StorePath, '-storetype', 'PKCS12', '-storepass', $storePassword,
            '-keypass', $storePassword, '-noprompt')
        if ($KeyGroup) { $generate += @('-groupname', $KeyGroup) }
        Invoke-Keytool $generate
        Invoke-Keytool @('-certreq', '-alias', $Alias, '-keystore', $StorePath, '-storepass', $storePassword,
            '-file', $csr)
        $sign = @('-gencert', '-alias', $CaAlias, '-keystore', $CaStorePath, '-storepass', $storePassword,
            '-infile', $csr, '-outfile', $signedCertificate, '-rfc', '-validity', '3650', '-ext', $Usage)
        if ($SubjectAlternativeName) { $sign += @('-ext', "SAN=$SubjectAlternativeName") }
        Invoke-Keytool $sign
        if (-not (Test-Path -LiteralPath $CaCertificatePath)) { throw 'RocketMQ certificate authority certificate is missing.' }
        Invoke-Keytool @('-importcert', '-alias', $CaAlias, '-file', $CaCertificatePath,
            '-keystore', $StorePath, '-storepass', $storePassword, '-noprompt')
        Invoke-Keytool @('-importcert', '-alias', $Alias, '-file', $signedCertificate,
            '-keystore', $StorePath, '-storepass', $storePassword, '-noprompt')
    }
    return $signedCertificate
}

New-CertificateAuthority $serverCaStore $serverCaAlias 'OneCard Local RocketMQ Server CA' `
    (Join-Path $serverDirectory 'server-ca.crt')
New-CertificateAuthority $clientCaStore $clientCaAlias 'OneCard Local RocketMQ Client CA' `
    (Join-Path $serverDirectory 'client-ca.crt')

$serverStore = Join-Path $certificateRoot 'server.p12'
$serverCert = New-IssuedCertificate 'rocketmq-server' 'RSA' '' 'EKU=serverAuth' $serverStore $serverCaStore `
    $serverCaAlias (Join-Path $serverDirectory 'server-ca.crt') 'CN=OneCard Local RocketMQ' `
    'dns:onecard-rocketmq-namesrv,dns:onecard-rocketmq-broker'
$serverKey = Join-Path $serverDirectory 'server.key'
if (-not (Test-Path -LiteralPath $serverKey)) {
    & $java (Join-Path $PSScriptRoot 'Export-Pkcs12PrivateKey.java') $serverStore 'rocketmq-server' $storePassword $serverKey
    if ($LASTEXITCODE -ne 0) { throw 'RocketMQ server private key export failed.' }
}
Copy-Item -LiteralPath $serverCert -Destination (Join-Path $serverDirectory 'server.crt') -Force

$clientFiles = @{}
foreach ($service in @('account', 'transaction', 'payment', 'notification', 'access', 'device')) {
    $directory = Join-Path $certificateRoot $service
    $alias = "rocketmq-$service-client"
    $store = Join-Path $certificateRoot "$alias.p12"
    $certificate = New-IssuedCertificate $alias 'EC' 'secp256r1' 'EKU=clientAuth' $store $clientCaStore `
        $clientCaAlias (Join-Path $serverDirectory 'client-ca.crt') "CN=OneCard RocketMQ $service client"
    $privateKey = Join-Path $directory 'client.key'
    if (-not (Test-Path -LiteralPath $privateKey)) {
        & $java (Join-Path $PSScriptRoot 'Export-Pkcs12PrivateKey.java') $store $alias $storePassword $privateKey
        if ($LASTEXITCODE -ne 0) { throw "RocketMQ $service private key export failed." }
    }
    Copy-Item -LiteralPath $certificate -Destination (Join-Path $directory 'client.crt') -Force
    Copy-Item -LiteralPath (Join-Path $serverDirectory 'server-ca.crt') `
        -Destination (Join-Path $directory 'server-ca.crt') -Force
    $accessKey = [Convert]::ToHexString([System.Security.Cryptography.RandomNumberGenerator]::GetBytes(16)).ToLowerInvariant()
    $secretKey = [Convert]::ToHexString([System.Security.Cryptography.RandomNumberGenerator]::GetBytes(32)).ToLowerInvariant()
    [System.IO.File]::WriteAllText((Join-Path $directory 'access-key'), $accessKey, [System.Text.UTF8Encoding]::new($false))
    [System.IO.File]::WriteAllText((Join-Path $directory 'secret-key'), $secretKey, [System.Text.UTF8Encoding]::new($false))
    $clientFiles[$service] = @{ accessKey = $accessKey; secretKey = $secretKey }
}

$deviceTopics = @('onecard-device-consumption', 'onecard-device-access', 'onecard-device-verification',
    'onecard-device-state', 'onecard-device-command')
$aclAccounts = [System.Collections.Generic.List[string]]::new()
$aclAccounts.Add("  - accessKey: $($clientFiles.device.accessKey)")
$aclAccounts.Add("    secretKey: $($clientFiles.device.secretKey)")
$aclAccounts.Add('    admin: false')
$aclAccounts.Add('    defaultTopicPerm: DENY')
$aclAccounts.Add('    defaultGroupPerm: DENY')
$aclAccounts.Add('    topicPerms:')
foreach ($topic in $deviceTopics) { $aclAccounts.Add("      - $topic=PUB") }
$aclAccounts.Add('    groupPerms:')
$aclAccounts.Add('      - onecard-device-outbox=PUB')
$aclAccounts.Add("  - accessKey: $($clientFiles.access.accessKey)")
$aclAccounts.Add("    secretKey: $($clientFiles.access.secretKey)")
$aclAccounts.Add('    admin: false')
$aclAccounts.Add('    defaultTopicPerm: DENY')
$aclAccounts.Add('    defaultGroupPerm: DENY')
$aclAccounts.Add('    topicPerms:')
$aclAccounts.Add('      - onecard-device-access=SUB')
$aclAccounts.Add('      - onecard-device-verification=SUB')
$aclAccounts.Add('    groupPerms:')
$aclAccounts.Add('      - onecard-access-device-access=SUB')
$aclAccounts.Add('      - onecard-access-device-verification=SUB')
$aclAccounts.Add("  - accessKey: $($clientFiles.transaction.accessKey)")
$aclAccounts.Add("    secretKey: $($clientFiles.transaction.secretKey)")
$aclAccounts.Add('    admin: false')
$aclAccounts.Add('    defaultTopicPerm: DENY')
$aclAccounts.Add('    defaultGroupPerm: DENY')
$aclAccounts.Add('    topicPerms:')
$aclAccounts.Add('      - onecard-device-consumption=SUB')
$aclAccounts.Add('    groupPerms:')
$aclAccounts.Add('      - onecard-transaction-device-consumption=SUB')
[System.IO.File]::WriteAllLines((Join-Path $serverDirectory 'plain_acl.yml'), @('accounts:') + $aclAccounts,
    [System.Text.UTF8Encoding]::new($false))

$environmentFile = Join-Path $repoRoot '.env.docker'
$environmentMap = @{}
foreach ($line in Get-Content -LiteralPath $environmentFile) {
    if ($line -match '^([^#=]+)=(.*)$') { $environmentMap[$matches[1]] = $matches[2] }
}
$environmentMap['ROCKETMQ_SERVER_SECRET_DIR'] = $serverDirectory
$environmentMap['ROCKETMQ_ACCOUNT_SECRET_DIR'] = Join-Path $certificateRoot 'account'
$environmentMap['ROCKETMQ_DEVICE_SECRET_DIR'] = Join-Path $certificateRoot 'device'
$environmentMap['ROCKETMQ_ACCESS_SECRET_DIR'] = Join-Path $certificateRoot 'access'
$environmentMap['ROCKETMQ_TRANSACTION_SECRET_DIR'] = Join-Path $certificateRoot 'transaction'
$environmentMap['ROCKETMQ_PAYMENT_SECRET_DIR'] = Join-Path $certificateRoot 'payment'
$environmentMap['ROCKETMQ_NOTIFICATION_SECRET_DIR'] = Join-Path $certificateRoot 'notification'
$environmentMap['DEVICE_OUTBOX_ENABLED'] = 'true'
$environmentMap['ACCESS_DEVICE_ACCESS_CONSUMER_ENABLED'] = 'true'
$environmentMap['ACCESS_DEVICE_VERIFICATION_CONSUMER_ENABLED'] = 'true'
$environmentMap['TRANSACTION_DEVICE_CONSUMER_ENABLED'] = 'true'
$environmentMap['ACCOUNT_OUTBOX_ENABLED'] = 'false'
$environmentMap['TRANSACTION_NOTIFICATION_OUTBOX_ENABLED'] = 'false'
$environmentMap['PAYMENT_NOTIFICATION_OUTBOX_ENABLED'] = 'false'
$lines = foreach ($name in ($environmentMap.Keys | Sort-Object)) { "$name=$($environmentMap[$name])" }
[System.IO.File]::WriteAllLines($environmentFile, $lines, [System.Text.UTF8Encoding]::new($false))

Write-Output 'Local RocketMQ mTLS/ACL identities and restricted topic permissions were prepared in the ignored simulator directory.'
