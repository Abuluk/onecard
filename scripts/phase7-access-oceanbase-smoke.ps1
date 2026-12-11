param(
    [string] $ContainerName
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repositoryRoot = Split-Path -Parent $PSScriptRoot
$composeFile = Join-Path $repositoryRoot 'deploy/monitoring/docker-compose.yml'
$runId = [guid]::NewGuid().ToString('N').Substring(0, 10)
$databaseName = "phase7_access_$runId"
$applicationUsername = "phase7app_$runId"
$applicationPassword = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24))
$proxyName = "phase7-access-tcp-$runId"
$databaseCreated = $false
$proxyStarted = $false
$startedContainer = $false
$selectedContainer = $null
$oldEnvironment = @{}

function Find-HealthyOceanBaseContainer {
    $runningContainers = & docker ps --filter status=running --format '{{.Names}}'
    foreach ($candidate in $runningContainers) {
        $service = & docker inspect --format '{{index .Config.Labels "com.docker.compose.service"}}' $candidate
        if ($service -ne 'onecard-oceanbase') { continue }
        $health = & docker inspect --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' $candidate
        if ($health -eq 'healthy') { return $candidate }
    }
    return $null
}

function Wait-ForHealthyOceanBase([string] $Name, [int] $TimeoutSeconds) {
    $deadline = [DateTime]::UtcNow.AddSeconds($TimeoutSeconds)
    do {
        $health = & docker inspect --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' $Name 2>$null
        if ($health -eq 'healthy') { return }
        Start-Sleep -Seconds 2
    } while ([DateTime]::UtcNow -lt $deadline)
    throw 'The local OceanBase development container did not become healthy.'
}

try {
    Set-Location $repositoryRoot
    if ($ContainerName) {
        $selectedContainer = $ContainerName
        $health = & docker inspect --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' $selectedContainer
        if ($health -ne 'healthy') { throw 'The requested OceanBase container is not healthy.' }
    } else {
        $selectedContainer = Find-HealthyOceanBaseContainer
    }
    if (-not $selectedContainer) {
        & docker compose --file $composeFile --profile business-data up --detach onecard-oceanbase
        if ($LASTEXITCODE -ne 0) { throw 'Could not start the local OceanBase development container.' }
        $startedContainer = $true
        $deadline = [DateTime]::UtcNow.AddSeconds(30)
        do {
            $selectedContainer = Find-HealthyOceanBaseContainer
            if ($selectedContainer) { break }
            Start-Sleep -Seconds 1
        } while ([DateTime]::UtcNow -lt $deadline)
        if (-not $selectedContainer) { throw 'The OceanBase Compose service did not create a running container.' }
        Wait-ForHealthyOceanBase $selectedContainer 300
    }

    $networkName = & docker inspect --format '{{range $network, $settings := .NetworkSettings.Networks}}{{$network}}{{end}}' $selectedContainer
    $databaseIp = & docker inspect --format '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' $selectedContainer
    if ($databaseIp -notmatch '^[0-9.]+$' -or -not $networkName) {
        throw 'OceanBase network metadata is unavailable.'
    }

    $createSql = "CREATE DATABASE $databaseName;`nCREATE USER '$applicationUsername' IDENTIFIED BY '$applicationPassword';`nGRANT SELECT, INSERT ON $databaseName.* TO '$applicationUsername';`n"
    $createSql | & docker exec --interactive $selectedContainer obclient -h 127.0.0.1 -P 2881 -u root@sys
    if ($LASTEXITCODE -ne 0) { throw 'Could not create an isolated OceanBase schema and DML account.' }
    $databaseCreated = $true

    $portProbe = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, 0)
    $portProbe.Start()
    $proxyPort = ([System.Net.IPEndPoint] $portProbe.LocalEndpoint).Port
    $portProbe.Stop()

    $proxyScript = @'
import select
import socket
import socketserver
import sys

def bridge(left, right):
    try:
        while True:
            readable, _, _ = select.select([left, right], [], [])
            for source in readable:
                data = source.recv(65536)
                if not data:
                    return
                (right if source is left else left).sendall(data)
    finally:
        left.close()
        right.close()

class Handler(socketserver.BaseRequestHandler):
    def handle(self):
        upstream = socket.create_connection((sys.argv[1], int(sys.argv[2])))
        bridge(self.request, upstream)

class Server(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    daemon_threads = True

Server(('0.0.0.0', 2881), Handler).serve_forever()
'@
    $encodedProxy = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($proxyScript))
    & docker run --detach --name $proxyName --network bridge --publish "127.0.0.1:${proxyPort}:2881" `
        python:3.12-alpine python -c "import base64;exec(base64.b64decode('$encodedProxy'))" $databaseIp 2881 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Could not start the temporary OceanBase TCP forwarder.' }
    $proxyStarted = $true
    & docker network connect $networkName $proxyName
    if ($LASTEXITCODE -ne 0) { throw 'Could not connect the temporary TCP forwarder to the OceanBase network.' }

    $deadline = [DateTime]::UtcNow.AddSeconds(20)
    $proxyReady = $false
    while ([DateTime]::UtcNow -lt $deadline -and -not $proxyReady) {
        $client = [System.Net.Sockets.TcpClient]::new()
        try {
            $client.Connect('127.0.0.1', $proxyPort)
            $proxyReady = $client.Connected
        } catch {
            Start-Sleep -Milliseconds 250
        } finally {
            $client.Dispose()
        }
    }
    if (-not $proxyReady) { throw 'Temporary OceanBase TCP forwarding did not become ready.' }

    $environmentValues = @{
        PHASE7_OCEANBASE_URL = "jdbc:mysql://127.0.0.1:${proxyPort}/${databaseName}?sessionVariables=ob_query_timeout=60000000"
        PHASE7_OCEANBASE_USERNAME = 'root@sys'
        PHASE7_OCEANBASE_PASSWORD = ''
        PHASE7_OCEANBASE_APP_USERNAME = "${applicationUsername}@sys"
        PHASE7_OCEANBASE_APP_PASSWORD = $applicationPassword
    }
    foreach ($entry in $environmentValues.GetEnumerator()) {
        $oldEnvironment[$entry.Key] = [Environment]::GetEnvironmentVariable($entry.Key, 'Process')
        [Environment]::SetEnvironmentVariable($entry.Key, $entry.Value, 'Process')
    }

    $mavenArguments = @(
        '--batch-mode', '--no-transfer-progress',
        '-pl', 'services/onecard-access-service', '-am',
        '-Dtest=AccessOceanBasePhase7IntegrationTest',
        '-Dsurefire.failIfNoSpecifiedTests=false',
        'test'
    )
    & .\mvnw.cmd @mavenArguments
    if ($LASTEXITCODE -ne 0) { throw 'Phase 7 OceanBase migration, DML grant, or append-only checks failed.' }
    Write-Output "Phase 7 OceanBase V1–V18 migrations, isolated DML access, and append-only checks passed on $selectedContainer."
} finally {
    foreach ($key in $oldEnvironment.Keys) {
        [Environment]::SetEnvironmentVariable($key, $oldEnvironment[$key], 'Process')
    }
    if ($proxyStarted) { & docker rm --force $proxyName | Out-Null }
    if ($databaseCreated) {
        $cleanupSql = "DROP DATABASE IF EXISTS $databaseName;`nDROP USER IF EXISTS '$applicationUsername';`n"
        $cleanupSql | & docker exec --interactive $selectedContainer obclient -h 127.0.0.1 -P 2881 -u root@sys | Out-Null
        if ($LASTEXITCODE -ne 0) { Write-Warning 'OceanBase temporary schema/account cleanup did not complete.' }
    }
    if ($startedContainer -and $selectedContainer) {
        & docker compose --file $composeFile --profile business-data stop onecard-oceanbase | Out-Null
    }
}
