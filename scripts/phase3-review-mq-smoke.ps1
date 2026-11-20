param(
    [Parameter(Mandatory = $true)][string]$SshTarget,
    [string]$Network = 'onecard-dev_onecard-private',
    [switch]$OceanBase,
    [switch]$Compensation
)

$ErrorActionPreference = 'Stop'
$runId = [Guid]::NewGuid().ToString('N').Substring(0, 12)
$namesrv = "onecard-phase3-mq-ns-$runId"
$broker = "onecard-phase3-mq-broker-$runId"
$remoteDir = "/home/admin1/onecard-phase3-mq-$runId"
$fixturePath = Join-Path ([IO.Path]::GetTempPath()) "onecard-review-mq-$runId.json"
$accountSchema = "onecard_review_account_$runId"
$transactionSchema = "onecard_review_transaction_$runId"
$schemasCreated = $false
$tunnel = $null
$environmentNames = @('ONECARD_REVIEW_MQ_IT_ENABLED', 'ONECARD_REVIEW_MQ_NAMESRV', 'ONECARD_REVIEW_MQ_TOPIC',
    'ONECARD_REVIEW_MQ_FIXTURE', 'ONECARD_REVIEW_ACCOUNT_DB_URL', 'ONECARD_REVIEW_TRANSACTION_DB_URL',
    'ONECARD_REVIEW_DB_USER', 'ONECARD_REVIEW_DB_PASSWORD', 'ONECARD_REVIEW_MQ_PRIVATE_KEY', 'ONECARD_REVIEW_MQ_PUBLIC_KEY',
    'ONECARD_REVIEW_COMPENSATION_IT')
$previousEnvironment = @{}
foreach ($name in $environmentNames) {
    $previousEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
    [Environment]::SetEnvironmentVariable($name, $null, 'Process')
}

function Invoke-Remote([string]$Command) {
    $result = ssh -o BatchMode=yes $SshTarget $Command
    if ($LASTEXITCODE -ne 0) { throw 'Remote RocketMQ smoke operation failed.' }
    return $result
}

try {
    $privatePem = @(Invoke-Remote 'openssl genpkey -algorithm ED25519 2>/dev/null') -join "`n"
    if (-not $privatePem) { throw 'Unable to generate the temporary review signing key.' }
    $env:ONECARD_REVIEW_MQ_PRIVATE_KEY = ($privatePem | ssh -o BatchMode=yes $SshTarget 'openssl pkcs8 -topk8 -nocrypt -outform DER 2>/dev/null | base64 -w0')
    if ($LASTEXITCODE -ne 0 -or -not $env:ONECARD_REVIEW_MQ_PRIVATE_KEY) { throw 'Unable to encode the temporary signing key.' }
    $env:ONECARD_REVIEW_MQ_PUBLIC_KEY = ($privatePem | ssh -o BatchMode=yes $SshTarget 'openssl pkey -pubout -outform DER 2>/dev/null | base64 -w0')
    if ($LASTEXITCODE -ne 0 -or -not $env:ONECARD_REVIEW_MQ_PUBLIC_KEY) { throw 'Unable to derive the temporary verification key.' }
    $privatePem = $null
    Invoke-Remote "mkdir -m 700 '$remoteDir'" | Out-Null
    scp -q (Join-Path $PSScriptRoot '../tests/rocketmq/phase3-broker.conf') ("${SshTarget}:$remoteDir/broker.conf")
    if ($LASTEXITCODE -ne 0) { throw 'Unable to transfer isolated broker configuration.' }
    Invoke-Remote "chmod 755 '$remoteDir'; chmod 644 '$remoteDir/broker.conf'" | Out-Null
    $image = Invoke-Remote 'docker inspect -f "{{.Config.Image}}" onecard-dev-onecard-rocketmq-broker-1'
    Invoke-Remote "docker run -d --name '$namesrv' --network '$Network' --network-alias '$namesrv' --memory 512m -e 'JAVA_OPT_EXT=-Xms128m -Xmx256m' '$image' sh mqnamesrv" | Out-Null
    Invoke-Remote "docker run -d --name '$broker' --network '$Network' --memory 1g -e 'JAVA_OPT_EXT=-Xms256m -Xmx512m -Xmn128m' -v '$remoteDir/broker.conf:/home/rocketmq/broker.conf:ro' '$image' sh mqbroker -n '${namesrv}:9876' -c /home/rocketmq/broker.conf" | Out-Null
    $namesrvIp = Invoke-Remote "docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' '$namesrv'"
    $brokerIp = Invoke-Remote "docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' '$broker'"
    $tunnelArgs = @('-o', 'BatchMode=yes', '-o', 'ExitOnForwardFailure=yes', '-N', '-L', "127.0.0.1:31976:${namesrvIp}:9876", '-L', "127.0.0.1:31911:${brokerIp}:31911", '-L', "127.0.0.1:31909:${brokerIp}:31909")
    if ($OceanBase) {
        $schemasCreated = $true
        "CREATE DATABASE $accountSchema; CREATE DATABASE $transactionSchema;" | ssh -o BatchMode=yes $SshTarget 'docker exec -i onecard-dev-onecard-oceanbase-1 obclient -h 127.0.0.1 -u root@onecard -P 2881'
        if ($LASTEXITCODE -ne 0) { throw 'Unable to create isolated review schemas.' }
        $databaseIp = Invoke-Remote "docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' onecard-dev-onecard-oceanbase-1"
        $tunnelArgs += @('-L', "127.0.0.1:31982:${databaseIp}:2881")
        $env:ONECARD_REVIEW_ACCOUNT_DB_URL = "jdbc:mysql://127.0.0.1:31982/$accountSchema"
        $env:ONECARD_REVIEW_TRANSACTION_DB_URL = "jdbc:mysql://127.0.0.1:31982/$transactionSchema"
        $env:ONECARD_REVIEW_DB_USER = 'root@onecard'
        $env:ONECARD_REVIEW_DB_PASSWORD = ''
    }
    $tunnel = Start-Process ssh -WindowStyle Hidden -PassThru -ArgumentList ($tunnelArgs + $SshTarget)
    $ready = $false
    for ($attempt = 0; $attempt -lt 90; $attempt++) {
        Start-Sleep -Seconds 2
        if ($tunnel.HasExited) { throw 'RocketMQ SSH tunnel terminated.' }
        $probe = ssh -o BatchMode=yes $SshTarget "docker exec '$namesrv' sh mqadmin clusterList -n 127.0.0.1:9876 2>/dev/null"
        if ($LASTEXITCODE -eq 0 -and ($probe -join "`n") -match 'onecard-phase3-review') { $ready = $true; break }
        if ($attempt -gt 0 -and $attempt % 15 -eq 0) { Write-Output 'Waiting for isolated RocketMQ broker.' }
    }
    if (-not $ready) {
        Invoke-Remote "docker logs --tail 20 '$broker' 2>&1" | Write-Output
        throw 'Isolated RocketMQ broker did not become ready.'
    }
    $env:ONECARD_REVIEW_MQ_IT_ENABLED = 'true'
    $env:ONECARD_REVIEW_MQ_NAMESRV = '127.0.0.1:31976'
    $env:ONECARD_REVIEW_MQ_TOPIC = "onecard-review-it-$runId"
    $env:ONECARD_REVIEW_MQ_FIXTURE = $fixturePath
    $env:ONECARD_REVIEW_COMPENSATION_IT = $Compensation.ToString().ToLowerInvariant()
    & (Join-Path $PSScriptRoot '../mvnw.cmd') -q -pl services/onecard-account-service -am '-Dtest=AccountReviewOutboxRocketMqIntegrationTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
    if ($LASTEXITCODE -ne 0) { throw 'Account review outbox integration test failed.' }
    & (Join-Path $PSScriptRoot '../mvnw.cmd') -q -pl services/onecard-transaction-service -am '-Dtest=AccountReviewRocketMqIntegrationTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
    if ($LASTEXITCODE -ne 0) { throw 'Account review RocketMQ integration test failed.' }
    Write-Output 'Account review RocketMQ retry and duplicate-delivery smoke passed.'
} finally {
    if ($tunnel -and -not $tunnel.HasExited) { Stop-Process -Id $tunnel.Id }
    if (Test-Path -LiteralPath $fixturePath) { Remove-Item -LiteralPath $fixturePath }
    if ($schemasCreated -and $accountSchema -match '^onecard_review_account_[a-f0-9]{12}$' -and $transactionSchema -match '^onecard_review_transaction_[a-f0-9]{12}$') {
        "DROP DATABASE IF EXISTS $accountSchema; DROP DATABASE IF EXISTS $transactionSchema;" | ssh -o BatchMode=yes $SshTarget 'docker exec -i onecard-dev-onecard-oceanbase-1 obclient -h 127.0.0.1 -u root@onecard -P 2881' | Out-Null
        if ($LASTEXITCODE -ne 0) { Write-Warning 'Unable to remove isolated review schemas.' }
    }
    ssh -o BatchMode=yes $SshTarget "docker rm -f '$broker' '$namesrv' >/dev/null 2>&1; rm -f '$remoteDir/broker.conf'; rmdir '$remoteDir' 2>/dev/null || true" | Out-Null
    foreach ($name in $environmentNames) {
        [Environment]::SetEnvironmentVariable($name, $previousEnvironment[$name], 'Process')
    }
}
