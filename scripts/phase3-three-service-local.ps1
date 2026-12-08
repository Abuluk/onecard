param(
    [ValidateRange(1, 86400)]
    [int] $DurationSeconds = 600,
    [ValidateRange(0.1, 100)]
    [double] $RatePerSecond = 1,
    [ValidateRange(2, 100000)]
    [int] $Accounts = 600,
    [ValidateRange(50, 3000)]
    [int] $Concurrency = 50
)

$ErrorActionPreference = "Stop"
$repositoryRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$runId = [guid]::NewGuid().ToString("N").Substring(0, 10)
$runtimeDirectory = Join-Path $env:TEMP "onecard-phase3-local-$runId"
$networkName = "onecard-phase3-local-$runId"
$databaseContainer = "onecard-phase3-oceanbase-$runId"
$oceanbaseImage = "oceanbase/oceanbase-ce:4.4.2-lts@sha256:eaa2c3b3513fa21e4a658f197c1deb93c9d6b6eb742cfa5ef0f085f82b9cec54"
$keycloakImage = "quay.io/keycloak/keycloak:26.8.1@sha256:3f3c5f8e03c614774b4bd9173b88391fefa4153bfc010d8012d59ad825377332"
$applicationImage = "onecard-dev-onecard-transaction-service:latest"
$savedEnvironment = @{}
$containerCreated = $false
$networkCreated = $false
$localPorts = @{}

function Assert-CommandSucceeded([string] $Message) {
    if ($LASTEXITCODE -ne 0) { throw $Message }
}

function Get-FreeLoopbackPort {
    for ($attempt = 1; $attempt -le 100; $attempt++) {
        $port = Get-Random -Minimum 42000 -Maximum 60000
        $listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, $port)
        try {
            $listener.Start()
            $listener.Stop()
            return $port
        } catch {
            $listener.Stop()
        }
    }
    throw "Unable to select an unused loopback port for the local Phase 3 services."
}

try {
    New-Item -ItemType Directory -Path $runtimeDirectory | Out-Null

    $dockerHost = docker context inspect --format '{{.Endpoints.docker.Host}}'
    Assert-CommandSucceeded "Unable to inspect the Docker context."
    if ($dockerHost -match '^(ssh|tcp)://') {
        throw "The local Phase 3 runner requires the local Docker Desktop context."
    }
    $dockerMemoryBytes = [long](docker info --format '{{.MemTotal}}')
    Assert-CommandSucceeded "Unable to read the local Docker memory limit."
    if ($dockerMemoryBytes -lt 7GB) {
        throw "Docker Desktop needs at least 7 GiB allocated for the isolated OceanBase and three-service test."
    }

    Push-Location $repositoryRoot
    try {
        & .\mvnw.cmd --batch-mode --no-transfer-progress `
            -pl services/onecard-account-service,services/onecard-risk-service,services/onecard-transaction-service `
            -am -DskipTests package
        Assert-CommandSucceeded "Unable to package the current Phase 3 service jars."

        foreach ($module in @("account", "risk", "transaction")) {
            $serviceDirectory = Join-Path $repositoryRoot "services/onecard-$module-service"
            $jars = @(Get-ChildItem -LiteralPath (Join-Path $serviceDirectory "target") -Filter "*.jar" -File |
                Where-Object { $_.Name -notlike "original-*" -and $_.Name -notlike "*-sources.jar" })
            if ($jars.Count -ne 1) {
                throw "Expected one executable jar for the onecard-$module-service module, found $($jars.Count)."
            }
            Copy-Item -LiteralPath $jars[0].FullName -Destination (Join-Path $runtimeDirectory "$module.jar")
        }

        foreach ($containerPort in @(8080, 8082, 8088, 8083)) {
            $localPorts[$containerPort] = Get-FreeLoopbackPort
        }

        docker image inspect $applicationImage | Out-Null
        Assert-CommandSucceeded "The local Java 25 service runtime image is unavailable."
        docker image inspect $keycloakImage | Out-Null
        Assert-CommandSucceeded "The pinned local Keycloak 26.8.1 image is unavailable."
        docker image inspect $oceanbaseImage | Out-Null
        Assert-CommandSucceeded "The pinned local OceanBase 4.4.2 image is unavailable."

        docker network create $networkName | Out-Null
        Assert-CommandSucceeded "Unable to create the isolated local Phase 3 network."
        $networkCreated = $true

        $databaseStartCommand = "/usr/sbin/sshd && sed -i '/^[[:space:]]*create_tenant$/d' /root/boot/start.sh && /root/boot/start.sh"
        $databaseArguments = @(
            "run", "--detach", "--name", $databaseContainer,
            "--network", $networkName, "--network-alias", "onecard-oceanbase",
            "--memory", "7g", "--cpus", "4",
            "--ulimit", "nofile=655350:655350", "--ulimit", "stack=-1:-1",
            "--env", "MODE=MINI", "--env", "EXIT_WHILE_ERROR=YES",
            "--env", "OB_MEMORY_LIMIT=5G", "--env", "OB_SYSTEM_MEMORY=1G",
            "--env", "OB_DATAFILE_SIZE=2G", "--env", "OB_LOG_DISK_SIZE=4G",
            "--env", "OB_TENANT_NAME=sys", "--env", "OB_TENANT_MIN_CPU=1",
            "--env", "OB_TENANT_MAX_CPU=1", "--env", "OB_TENANT_MEMORY_SIZE=2G",
            "--env", "OB_TENANT_LOG_DISK_SIZE=1G",
            "--entrypoint", "bash", "--workdir", "/root",
            $oceanbaseImage, "-lc", $databaseStartCommand
        )
        & docker @databaseArguments | Out-Null
        Assert-CommandSucceeded "Unable to start the isolated local OceanBase container."
        $containerCreated = $true

        $databaseReady = $false
        $databaseDeadline = [DateTime]::UtcNow.AddMinutes(20)
        while ([DateTime]::UtcNow -lt $databaseDeadline) {
            $running = docker inspect --format '{{.State.Running}}' $databaseContainer 2>$null
            if ($LASTEXITCODE -ne 0 -or $running.Trim() -ne "true") { break }
            $tenantState = docker exec $databaseContainer obclient -h 127.0.0.1 -u root@sys -P 2881 `
                --connect-timeout=3 -N -e "SELECT STATUS FROM oceanbase.DBA_OB_TENANTS WHERE TENANT_NAME='sys'" 2>$null
            $tenantStateText = if ($null -eq $tenantState) { "" } else { ($tenantState | Out-String).Trim() }
            if ($LASTEXITCODE -eq 0 -and $tenantStateText -eq "NORMAL") {
                $databaseReady = $true
                break
            }
            Start-Sleep -Seconds 5
        }
        if (-not $databaseReady) {
            docker logs --tail 120 $databaseContainer
            throw "The isolated local OceanBase tenant did not become healthy within 20 minutes."
        }

        $environmentValues = @{
            PHASE3_APPLICATION_IMAGE = $applicationImage
            PHASE3_DOCKER_NETWORK = $networkName
            PHASE3_OCEANBASE_CONTAINER = $databaseContainer
            PHASE3_DATABASE_TENANT = "sys"
            PHASE3_KEYCLOAK_IMAGE = $keycloakImage
            PHASE3_LOCAL_PORT_8080 = [string]$localPorts[8080]
            PHASE3_LOCAL_PORT_8082 = [string]$localPorts[8082]
            PHASE3_LOCAL_PORT_8088 = [string]$localPorts[8088]
            PHASE3_LOCAL_PORT_8083 = [string]$localPorts[8083]
        }
        foreach ($name in $environmentValues.Keys) {
            $savedEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, "Process")
            [Environment]::SetEnvironmentVariable($name, $environmentValues[$name], "Process")
        }

        $pythonArguments = @(
            "scripts/phase3-three-service.py", "--local-docker",
            "--directory", $runtimeDirectory,
            "--duration", $DurationSeconds,
            "--rate", $RatePerSecond,
            "--accounts", $Accounts,
            "--concurrency", $Concurrency,
            "--application-pool-size", 32,
            "--transaction-pool-size", 32,
            "--transaction-recovery-workers", 8,
            "--downstream-concurrency", 32,
            "--downstream-timeout-seconds", 30,
            "--transaction-memory-limit", "1g",
            "--post-timeout-seconds", 90
        )
        & python @pythonArguments 2>&1 | Tee-Object -FilePath (Join-Path $runtimeDirectory "runner.log")
        $runnerExitCode = $LASTEXITCODE
        if ($runnerExitCode -ne 0) {
            throw "The local Phase 3 runner failed. Its report and logs remain under $runtimeDirectory."
        }
        Write-Output "Local Phase 3 run passed. Private report directory: $runtimeDirectory"
    } finally {
        Pop-Location
    }
} finally {
    foreach ($name in $savedEnvironment.Keys) {
        [Environment]::SetEnvironmentVariable($name, $savedEnvironment[$name], "Process")
    }
    if ($containerCreated) { docker rm --force $databaseContainer | Out-Null }
    if ($networkCreated) { docker network rm $networkName | Out-Null }
    if (Test-Path -LiteralPath $runtimeDirectory) {
        Remove-Item -LiteralPath (Join-Path $runtimeDirectory "realm.json") -Force -ErrorAction SilentlyContinue
        Get-ChildItem -LiteralPath $runtimeDirectory -Filter "*.jar" -File -ErrorAction SilentlyContinue |
            Remove-Item -Force -ErrorAction SilentlyContinue
        Remove-Item -LiteralPath (Join-Path $runtimeDirectory "startup-failure.json") -Force -ErrorAction SilentlyContinue
        Get-ChildItem -LiteralPath $runtimeDirectory -Filter "*.env" -File -ErrorAction SilentlyContinue |
            Remove-Item -Force -ErrorAction SilentlyContinue
    }
}
