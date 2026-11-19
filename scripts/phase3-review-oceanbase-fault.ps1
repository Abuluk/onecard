param([Parameter(Mandatory = $true)][string]$SshTarget)

$ErrorActionPreference = 'Stop'
$runId = [Guid]::NewGuid().ToString('N').Substring(0, 12)
$schema = "onecard_review_fault_$runId"
$coordination = Join-Path ([IO.Path]::GetTempPath()) "onecard-review-fault-$runId"
$database = 'onecard-dev-onecard-oceanbase-1'
$tunnel = $null
$test = $null
$schemaCreated = $false
$stopped = $false
$envNames = @('ONECARD_REVIEW_DB_FAULT_ENABLED', 'ONECARD_REVIEW_DB_FAULT_DIR', 'ONECARD_ACCOUNT_LEDGER_IT_URL',
    'ONECARD_ACCOUNT_LEDGER_IT_USERNAME', 'ONECARD_ACCOUNT_LEDGER_IT_PASSWORD', 'ONECARD_ACCOUNT_LEDGER_IT_SCHEMA')
$previous = @{}
foreach ($key in $envNames) { $previous[$key] = [Environment]::GetEnvironmentVariable($key, 'Process') }

function Wait-Marker([string]$Name, [int]$Seconds) {
    $deadline = [DateTime]::UtcNow.AddSeconds($Seconds)
    while (-not (Test-Path -LiteralPath (Join-Path $coordination $Name))) {
        if ($test.HasExited) { throw "Fault test exited before marker $Name." }
        if ([DateTime]::UtcNow -gt $deadline) { throw "Timed out waiting for $Name." }
        Start-Sleep -Seconds 1
    }
}

try {
    New-Item -ItemType Directory -Path $coordination | Out-Null
    $schemaCreated = $true
    "CREATE DATABASE $schema;" | ssh -o BatchMode=yes $SshTarget "docker exec -i $database obclient -h 127.0.0.1 -u root@onecard -P 2881"
    if ($LASTEXITCODE -ne 0) { throw 'Unable to create fault test schema.' }
    $ip = ssh -o BatchMode=yes $SshTarget "docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' $database"
    if ($LASTEXITCODE -ne 0 -or -not $ip) { throw 'Unable to locate OceanBase.' }
    $tunnel = Start-Process ssh -WindowStyle Hidden -PassThru -ArgumentList @('-o', 'BatchMode=yes', '-o', 'ExitOnForwardFailure=yes', '-N', '-L', "127.0.0.1:32982:${ip}:2881", $SshTarget)
    $env:ONECARD_REVIEW_DB_FAULT_ENABLED = 'true'
    $env:ONECARD_REVIEW_DB_FAULT_DIR = $coordination
    $env:ONECARD_ACCOUNT_LEDGER_IT_URL = "jdbc:mysql://127.0.0.1:32982/${schema}?connectTimeout=5000&socketTimeout=60000"
    $env:ONECARD_ACCOUNT_LEDGER_IT_USERNAME = 'root@onecard'
    $env:ONECARD_ACCOUNT_LEDGER_IT_PASSWORD = ''
    $env:ONECARD_ACCOUNT_LEDGER_IT_SCHEMA = $schema
    $arguments = @('/d', '/c', 'mvnw.cmd', '-q', '-pl', 'services/onecard-account-service', '-am',
        '-Dtest=AccountLedgerIntegrationTest#reviewRecoversAfterDatabaseStopsBeforeCommit', '-Dsurefire.failIfNoSpecifiedTests=false', 'test')
    $test = Start-Process cmd.exe -WindowStyle Hidden -PassThru -ArgumentList $arguments -WorkingDirectory (Resolve-Path (Join-Path $PSScriptRoot '..'))
    Wait-Marker 'before-commit' 300
    ssh -o BatchMode=yes $SshTarget "docker kill -s KILL $database" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Unable to stop OceanBase.' }
    $stopped = $true
    New-Item -ItemType File -Path (Join-Path $coordination 'database-stopped') | Out-Null
    Wait-Marker 'commit-failed' 60
    ssh -o BatchMode=yes $SshTarget "docker start $database" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Unable to restart OceanBase.' }
    $stopped = $false
    $ready = $false
    for ($attempt = 0; $attempt -lt 450; $attempt++) {
        Start-Sleep -Seconds 2
        'SELECT 1;' | ssh -o BatchMode=yes $SshTarget "docker exec -i $database obclient -h 127.0.0.1 -u root@onecard -P 2881 -N" 2>$null | Out-Null
        if ($LASTEXITCODE -eq 0) { $ready = $true; break }
    }
    if (-not $ready) { throw 'OceanBase did not recover.' }
    New-Item -ItemType File -Path (Join-Path $coordination 'database-ready') | Out-Null
    if (-not $test.WaitForExit(120000)) { throw 'Fault test did not finish after recovery.' }
    if ($test.ExitCode -ne 0) { throw 'Fault test assertions failed; inspect the account test report.' }
    Write-Output 'Review transaction recovered after OceanBase stopped before commit.'
} finally {
    if ($stopped) { ssh -o BatchMode=yes $SshTarget "docker start $database" | Out-Null }
    if ($test -and -not $test.HasExited) { & taskkill.exe /PID $test.Id /T /F 2>$null | Out-Null }
    if ($tunnel -and -not $tunnel.HasExited) { Stop-Process -Id $tunnel.Id }
    if ($schemaCreated -and $schema -match '^onecard_review_fault_[a-f0-9]{12}$') {
        "DROP DATABASE IF EXISTS $schema;" | ssh -o BatchMode=yes $SshTarget "docker exec -i $database obclient -h 127.0.0.1 -u root@onecard -P 2881" | Out-Null
        if ($LASTEXITCODE -ne 0) { Write-Warning "Unable to remove isolated schema $schema." }
    }
    if (Test-Path -LiteralPath $coordination) { Remove-Item -LiteralPath $coordination -Recurse -Force }
    foreach ($key in $envNames) { [Environment]::SetEnvironmentVariable($key, $previous[$key], 'Process') }
}
