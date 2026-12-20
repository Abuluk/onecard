[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$certificateDirectory = Join-Path $repoRoot '.tmp-device-simulator'
$keytool = (Get-Command keytool -ErrorAction Stop).Source
$java = (Get-Command java -ErrorAction Stop).Source
$node = (Get-Command node -ErrorAction Stop).Source
$storePasswordPath = Join-Path $certificateDirectory 'store-password'
$environmentFile = Join-Path $repoRoot '.env.docker'

if (Test-Path -LiteralPath $storePasswordPath) {
    $keyStorePassword = (Get-Content -LiteralPath $storePasswordPath -Raw).Trim()
} elseif (Test-Path -LiteralPath (Join-Path $certificateDirectory 'ca.p12')) {
    $existingPassword = Get-Content -LiteralPath $environmentFile | Where-Object { $_ -match '^DEVICE_PROTOCOL_KEY_STORE_PASSWORD=' } | Select-Object -First 1
    if (-not $existingPassword) { throw 'Existing simulator keystore needs its password from .env.docker.' }
    $keyStorePassword = $existingPassword.Substring('DEVICE_PROTOCOL_KEY_STORE_PASSWORD='.Length)
    [System.IO.File]::WriteAllText($storePasswordPath, $keyStorePassword, [System.Text.UTF8Encoding]::new($false))
} else {
    $randomBytes = [byte[]]::new(32)
    $randomGenerator = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    $randomGenerator.GetBytes($randomBytes)
    $randomGenerator.Dispose()
    $keyStorePassword = [Convert]::ToBase64String($randomBytes).TrimEnd('=').Replace('+', '-').Replace('/', '_')
    [System.IO.File]::WriteAllText($storePasswordPath, $keyStorePassword, [System.Text.UTF8Encoding]::new($false))
}

New-Item -ItemType Directory -Path $certificateDirectory -Force | Out-Null

function Invoke-Keytool([string[]]$Arguments) {
    & $keytool @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw "keytool failed with exit code $LASTEXITCODE"
    }
}

function New-SignedCertificate([string]$Alias, [string]$Algorithm, [string]$KeyOptions, [string]$Usage) {
    $storeName = if ($Alias -eq 'device-service') { 'server' } else { $Alias }
    $store = Join-Path $certificateDirectory "$storeName.p12"
    $request = Join-Path $certificateDirectory "$Alias.csr"
    $certificate = Join-Path $certificateDirectory "$Alias.crt"
    $subject = if ($Alias -eq 'device-service') { 'CN=localhost' } else { "CN=$Alias" }

    $generate = @(
        '-genkeypair', '-alias', $Alias, '-keyalg', $Algorithm, '-validity', '3650', '-dname', $subject,
        '-keystore', $store, '-storetype', 'PKCS12', '-storepass', $keyStorePassword, '-keypass', $keyStorePassword,
        '-noprompt'
    )
    if ($KeyOptions) { $generate += @('-groupname', $KeyOptions) }
    if ($Alias -eq 'device-service') { $generate += @('-ext', 'SAN=dns:localhost,ip:127.0.0.1') }
    Invoke-Keytool $generate
    Invoke-Keytool @('-certreq', '-alias', $Alias, '-keystore', $store, '-storepass', $keyStorePassword,
        '-file', $request)
    $sign = @('-gencert', '-alias', 'local-device-ca', '-keystore', (Join-Path $certificateDirectory 'ca.p12'),
        '-storepass', $keyStorePassword, '-infile', $request, '-outfile', $certificate, '-rfc', '-validity', '3650',
        '-ext', $Usage)
    if ($Alias -eq 'device-service') { $sign += @('-ext', 'SAN=dns:localhost,ip:127.0.0.1') }
    Invoke-Keytool $sign
    Invoke-Keytool @('-importcert', '-alias', 'local-device-ca', '-file', (Join-Path $certificateDirectory 'ca.crt'),
        '-keystore', $store, '-storepass', $keyStorePassword, '-noprompt')
    Invoke-Keytool @('-importcert', '-alias', $Alias, '-file', $certificate, '-keystore', $store,
        '-storepass', $keyStorePassword, '-noprompt')
}

$caStore = Join-Path $certificateDirectory 'ca.p12'
if (-not (Test-Path -LiteralPath $caStore)) {
    Invoke-Keytool @('-genkeypair', '-alias', 'local-device-ca', '-keyalg', 'RSA', '-keysize', '3072',
        '-validity', '3650', '-dname', 'CN=OneCard Local Device Simulator CA', '-ext', 'BC=ca:true,pathlen:1',
        '-ext', 'KU=keyCertSign,cRLSign', '-keystore', $caStore, '-storetype', 'PKCS12', '-storepass', $keyStorePassword,
        '-keypass', $keyStorePassword, '-noprompt')
    Invoke-Keytool @('-exportcert', '-alias', 'local-device-ca', '-keystore', $caStore,
        '-storepass', $keyStorePassword, '-rfc', '-file', (Join-Path $certificateDirectory 'ca.crt'))
}

if ((-not (Test-Path -LiteralPath (Join-Path $certificateDirectory 'server.p12'))) -and
        (Test-Path -LiteralPath (Join-Path $certificateDirectory 'device-service.p12'))) {
    Move-Item -LiteralPath (Join-Path $certificateDirectory 'device-service.p12') `
        -Destination (Join-Path $certificateDirectory 'server.p12')
}
if (-not (Test-Path -LiteralPath (Join-Path $certificateDirectory 'server.p12'))) {
    New-SignedCertificate 'device-service' 'RSA' '' 'EKU=serverAuth'
}
if (-not (Test-Path -LiteralPath (Join-Path $certificateDirectory 'simulator-client.p12'))) {
    New-SignedCertificate 'simulator-client' 'EC' 'secp256r1' 'EKU=clientAuth'
}
if (-not (Test-Path -LiteralPath (Join-Path $certificateDirectory 'simulator-access-client.p12'))) {
    New-SignedCertificate 'simulator-access-client' 'EC' 'secp256r1' 'EKU=clientAuth'
}

$trustStore = Join-Path $certificateDirectory 'trust.p12'
if (-not (Test-Path -LiteralPath $trustStore)) {
    Invoke-Keytool @('-importcert', '-alias', 'local-device-ca', '-file', (Join-Path $certificateDirectory 'ca.crt'),
        '-keystore', $trustStore, '-storetype', 'PKCS12', '-storepass', $keyStorePassword, '-noprompt')
}

$clientStore = Join-Path $certificateDirectory 'simulator-client.p12'
$clientKey = Join-Path $certificateDirectory 'simulator-client.key'
& $java (Join-Path $PSScriptRoot 'Export-Pkcs12PrivateKey.java') $clientStore 'simulator-client' $keyStorePassword $clientKey
if ($LASTEXITCODE -ne 0) {
    throw "Private key export failed with exit code $LASTEXITCODE"
}
$accessClientStore = Join-Path $certificateDirectory 'simulator-access-client.p12'
$accessClientKey = Join-Path $certificateDirectory 'simulator-access-client.key'
& $java (Join-Path $PSScriptRoot 'Export-Pkcs12PrivateKey.java') $accessClientStore 'simulator-access-client' $keyStorePassword $accessClientKey
if ($LASTEXITCODE -ne 0) {
    throw "Access simulator private key export failed with exit code $LASTEXITCODE"
}

$environment = [System.Collections.Generic.List[string]]::new()
$environmentMap = @{}
if (Test-Path -LiteralPath $environmentFile) {
    foreach ($line in Get-Content -LiteralPath $environmentFile) {
        if ($line -match '^([^#=]+)=(.*)$') { $environmentMap[$matches[1]] = $matches[2] }
    }
}
$snapshotPrivateKey = $environmentMap['ACCESS_SNAPSHOT_PRIVATE_KEY_PKCS8_BASE64']
$snapshotPublicKey = $environmentMap['ACCESS_SNAPSHOT_PUBLIC_KEY_X509_BASE64']
if (-not $snapshotPrivateKey -or -not $snapshotPublicKey) {
    $keyPairJson = & $node -e "const c=require('node:crypto');const k=c.generateKeyPairSync('ed25519');process.stdout.write(JSON.stringify({privateKey:k.privateKey.export({format:'der',type:'pkcs8'}).toString('base64'),publicKey:k.publicKey.export({format:'der',type:'spki'}).toString('base64')}))"
    if ($LASTEXITCODE -ne 0) { throw 'Local access snapshot key generation failed.' }
    $keyPair = $keyPairJson | ConvertFrom-Json
    $snapshotPrivateKey = $keyPair.privateKey
    $snapshotPublicKey = $keyPair.publicKey
}
$environmentMap['ACCESS_SNAPSHOT_PRIVATE_KEY_PKCS8_BASE64'] = $snapshotPrivateKey
$environmentMap['ACCESS_SNAPSHOT_PUBLIC_KEY_X509_BASE64'] = $snapshotPublicKey
$environmentMap['ACCESS_SNAPSHOT_DELIVERY_ENABLED'] = 'true'
$environmentMap['ACCESS_SNAPSHOT_KEY_ID'] = if ($environmentMap['ACCESS_SNAPSHOT_KEY_ID']) { $environmentMap['ACCESS_SNAPSHOT_KEY_ID'] } else { 'phase7-dev-key-v1' }
$environmentMap['DEVICE_REGISTRY_BROWSER_ADMIN_TENANT_ID'] = 'default'
$environmentMap['DEVICE_ACCOUNT_CLIENT_ID'] = 'onecard-device-to-account'
$environmentMap['DEVICE_TRANSACTION_CLIENT_ID'] = 'onecard-device-to-transaction'
$environmentMap['ACCESS_DEVICE_CLIENT_ID'] = 'onecard-access-to-device'
$environmentMap['ACCESS_SNAPSHOT_MANAGE_CLIENTS'] = 'onecard-access-to-device'
$environmentMap['DEVICE_ACCESS_SNAPSHOT_MANAGE_CLIENTS'] = 'onecard-access-to-device'
$environmentMap['DEVICE_REGISTRY_READ_CLIENTS'] = 'onecard-access-to-device'
$environmentMap['ONECARD_DEVICE_PROTOCOL_ENABLED'] = 'true'
$environmentMap['DEVICE_PROTOCOL_LISTENER_ENABLED'] = 'true'
$environmentMap['DEVICE_PROTOCOL_PORT'] = '8090'
$environmentMap['DEVICE_PROTOCOL_KEY_STORE'] = '/run/onecard/device-tls/server.p12'
$environmentMap['DEVICE_PROTOCOL_KEY_STORE_PASSWORD'] = $keyStorePassword
$environmentMap['DEVICE_PROTOCOL_TRUST_STORE'] = '/run/onecard/device-tls/trust.p12'
$environmentMap['DEVICE_PROTOCOL_TRUST_STORE_PASSWORD'] = $keyStorePassword
$environmentMap['DEVICE_PROTOCOL_STORE_TYPE'] = 'PKCS12'
$environmentMap['DEVICE_PROTOCOL_KEY_ALIAS'] = 'device-service'
$environmentMap['DEVICE_SIMULATOR_CERT_DIR'] = $certificateDirectory
$environmentMap['ACCESS_SNAPSHOT_MANAGEMENT_ENABLED'] = 'true'
$writtenEnvironmentKeys = @{}
if (Test-Path -LiteralPath $environmentFile) {
    foreach ($line in Get-Content -LiteralPath $environmentFile) {
        if ($line -match '^([^#=]+)=(.*)$' -and $environmentMap.ContainsKey($matches[1])) {
            $name = $matches[1]
            if (-not $writtenEnvironmentKeys.ContainsKey($name)) {
                $environment.Add("$name=$($environmentMap[$name])")
                $writtenEnvironmentKeys[$name] = $true
            }
        } else {
            $environment.Add($line)
        }
    }
}
foreach ($key in $environmentMap.Keys) {
    if (-not $writtenEnvironmentKeys.ContainsKey($key)) {
        $environment.Add("$key=$($environmentMap[$key])")
    }
}
[System.IO.File]::WriteAllLines($environmentFile, $environment, [System.Text.UTF8Encoding]::new($false))

$frontendEnvironmentFile = Join-Path $repoRoot 'frontend/.env.local'
$frontendEnvironment = [System.Collections.Generic.List[string]]::new()
if (Test-Path -LiteralPath $frontendEnvironmentFile) {
    foreach ($line in Get-Content -LiteralPath $frontendEnvironmentFile) {
        if ($line -notmatch '^DEVICE_SIMULATOR_(ENABLED|BASE_URL|CLIENT_CERT|CLIENT_KEY|ACCESS_CLIENT_CERT|ACCESS_CLIENT_KEY|SERVER_CA)=') {
            $frontendEnvironment.Add($line)
        }
    }
}
$frontendEnvironment.Add('DEVICE_SIMULATOR_ENABLED=true')
$frontendEnvironment.Add('DEVICE_SIMULATOR_BASE_URL=https://127.0.0.1:18090')
$frontendEnvironment.Add("DEVICE_SIMULATOR_CLIENT_CERT=$certificateDirectory/simulator-client.crt")
$frontendEnvironment.Add("DEVICE_SIMULATOR_CLIENT_KEY=$certificateDirectory/simulator-client.key")
$frontendEnvironment.Add("DEVICE_SIMULATOR_ACCESS_CLIENT_CERT=$certificateDirectory/simulator-access-client.crt")
$frontendEnvironment.Add("DEVICE_SIMULATOR_ACCESS_CLIENT_KEY=$certificateDirectory/simulator-access-client.key")
$frontendEnvironment.Add("DEVICE_SIMULATOR_SERVER_CA=$certificateDirectory/ca.crt")
[System.IO.File]::WriteAllLines($frontendEnvironmentFile, $frontendEnvironment, [System.Text.UTF8Encoding]::new($false))

Write-Output 'Local device simulator certificates prepared. Private keys were written only under the ignored simulator directory.'
