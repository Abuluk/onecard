param(
    [string] $SshTarget = 'admin1@192.168.0.41'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repositoryRoot = Split-Path -Parent $PSScriptRoot
$databaseContainer = 'onecard-dev-onecard-oceanbase-1'
$runId = [guid]::NewGuid().ToString('N').Substring(0, 10)
$databaseName = "phase7_access_$runId"
$applicationUsername = "phase7app_$runId"
$applicationPassword = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24))
$hostPort = Get-Random -Minimum 28820 -Maximum 29820
$databaseIp = $null
$tunnel = $null
$schemaCreated = $false

function Invoke-Remote([string] $RemoteCommand) {
    $output = & ssh -o BatchMode=yes -o ConnectTimeout=10 $SshTarget $RemoteCommand 2>&1
    if ($LASTEXITCODE -ne 0) {
        throw "Development OceanBase command failed on ${SshTarget}: $($output -join ' ')"
    }
    return ($output -join "`n").Trim()
}

function Wait-Tunnel([int] $TimeoutSeconds) {
    $deadline = [DateTime]::UtcNow.AddSeconds($TimeoutSeconds)
    do {
        $client = [System.Net.Sockets.TcpClient]::new()
        try {
            $connect = $client.ConnectAsync('127.0.0.1', $hostPort)
            if ($connect.Wait(500) -and $client.Connected) { return }
        } catch {
        } finally {
            $client.Dispose()
        }
        if ($tunnel.HasExited) { throw 'The SSH tunnel process exited before the database port became ready.' }
        Start-Sleep -Milliseconds 200
    } while ([DateTime]::UtcNow -lt $deadline)
    throw 'The SSH tunnel did not open the temporary OceanBase port.'
}

try {
    Set-Location $repositoryRoot
    $databaseStatus = Invoke-Remote "docker inspect --format '{{.State.Status}}' $databaseContainer"
    if ($databaseStatus -ne 'running') { throw "Development OceanBase container is not running on $SshTarget." }
    $databaseIp = Invoke-Remote "docker inspect --format '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' $databaseContainer"
    if ($databaseIp -notmatch '^[0-9.]+$') { throw 'Development OceanBase container IP is invalid.' }

    $schemaCreated = $true
    "CREATE DATABASE $databaseName; CREATE USER '$applicationUsername'@'%' IDENTIFIED BY '$applicationPassword'; GRANT SELECT,INSERT ON $databaseName.* TO '$applicationUsername'@'%';" | & ssh -o BatchMode=yes $SshTarget `
        "docker exec -i $databaseContainer obclient -h 127.0.0.1 -u root@onecard -P 2881"
    if ($LASTEXITCODE -ne 0) { throw "Could not create isolated OceanBase schema $databaseName." }

    $tunnelArguments = @('-o', 'BatchMode=yes', '-o', 'ExitOnForwardFailure=yes', '-N',
        '-L', "127.0.0.1:${hostPort}:${databaseIp}:2881", $SshTarget)
    $tunnel = Start-Process ssh -WindowStyle Hidden -PassThru -ArgumentList $tunnelArguments
    Wait-Tunnel 15

    $env:PHASE7_OCEANBASE_URL = "jdbc:mysql://127.0.0.1:${hostPort}/${databaseName}?sessionVariables=ob_query_timeout=60000000"
    $env:PHASE7_OCEANBASE_USERNAME = 'root@onecard'
    $env:PHASE7_OCEANBASE_PASSWORD = ''
    $env:PHASE7_OCEANBASE_APP_USERNAME = "$applicationUsername@onecard"
    $env:PHASE7_OCEANBASE_APP_PASSWORD = $applicationPassword

    $mavenArguments = @(
        '--batch-mode', '--no-transfer-progress',
        '-pl', 'services/onecard-access-service', '-am',
        '-Dtest=AccessOceanBasePhase7IntegrationTest',
        '-Dsurefire.failIfNoSpecifiedTests=false',
        'test'
    )
    & .\mvnw.cmd @mavenArguments
    if ($LASTEXITCODE -ne 0) { throw 'Phase 7 OceanBase migrations, read/write, or append-only checks failed.' }

    Write-Output "Phase 7 OceanBase V1-V13 migrations, read/write, application grants, and append-only checks passed using isolated schema $databaseName on $SshTarget."
}
finally {
    if ($tunnel -and -not $tunnel.HasExited) {
        Stop-Process -Id $tunnel.Id -Force -ErrorAction SilentlyContinue
        Wait-Process -Id $tunnel.Id -Timeout 5 -ErrorAction SilentlyContinue
    }
    if ($schemaCreated -and $databaseName -match '^phase7_access_[a-f0-9]{10}$' -and $applicationUsername -match '^phase7app_[a-f0-9]{10}$') {
        "DROP DATABASE IF EXISTS $databaseName; DROP USER IF EXISTS '$applicationUsername'@'%';" | & ssh -o BatchMode=yes $SshTarget `
            "docker exec -i $databaseContainer obclient -h 127.0.0.1 -u root@onecard -P 2881" | Out-Null
        if ($LASTEXITCODE -ne 0) { Write-Warning "Could not remove isolated OceanBase schema $databaseName." }
    }
    Remove-Item Env:\PHASE7_OCEANBASE_URL -ErrorAction SilentlyContinue
    Remove-Item Env:\PHASE7_OCEANBASE_USERNAME -ErrorAction SilentlyContinue
    Remove-Item Env:\PHASE7_OCEANBASE_PASSWORD -ErrorAction SilentlyContinue
    Remove-Item Env:\PHASE7_OCEANBASE_APP_USERNAME -ErrorAction SilentlyContinue
    Remove-Item Env:\PHASE7_OCEANBASE_APP_PASSWORD -ErrorAction SilentlyContinue
}
