param(
    [string] $SshTarget = "admin1@192.168.0.41",
    [ValidatePattern('^[a-f0-9]{12}$')]
    [string] $ReuseSuffix,
    [switch] $UseOceanBase
)

$ErrorActionPreference = "Stop"
$suffix = [guid]::NewGuid().ToString("N").Substring(0, 12)
$containerSuffix = if ($ReuseSuffix) { $ReuseSuffix } else { $suffix }
$network = "onecard-phase2-fault-$containerSuffix"
$namesrv = "onecard-phase2-fault-namesrv-$containerSuffix"
$broker = "onecard-phase2-fault-broker-$containerSuffix"
$remoteDir = "/home/admin1/onecard-dev/phase2/fault-$containerSuffix"
$outputDir = Join-Path (Resolve-Path (Join-Path $PSScriptRoot "../artifacts")) "phase2-rocketmq-fault-$suffix"
$coordination = Join-Path $outputDir "coordination"
$savedEnvironment = @{}
$tunnel = $null
$testProcess = $null

function Get-FreePort {
    $listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
    $listener.Start()
    $port = $listener.LocalEndpoint.Port
    $listener.Stop()
    return $port
}

function Invoke-Remote([string] $Command) {
    $result = ssh -o BatchMode=yes $SshTarget $Command 2>&1 | Out-String
    if ($LASTEXITCODE -ne 0) { throw "Remote operation failed: $result" }
    return $result.Trim()
}

function Wait-Marker([string] $Name, [int] $Seconds) {
    $deadline = [DateTime]::UtcNow.AddSeconds($Seconds)
    while (-not (Test-Path -LiteralPath (Join-Path $coordination $Name))) {
        if ($testProcess.HasExited) { throw "Integration test exited before marker $Name; see test logs." }
        if ([DateTime]::UtcNow -ge $deadline) { throw "Timed out waiting for marker $Name; see test logs." }
        Start-Sleep -Milliseconds 250
        $testProcess.Refresh()
    }
}

try {
    New-Item -ItemType Directory -Path $coordination -Force | Out-Null
    $namesrvPort = Get-FreePort
    if ($ReuseSuffix) {
        $brokerPort = [int](Invoke-Remote "sed -n 's/^listenPort=//p' '$remoteDir/broker.conf'")
        if ($brokerPort -lt 1024 -or $brokerPort -gt 65535 -or $brokerPort -eq $namesrvPort) {
            throw "Existing broker port is invalid or conflicts with the nameserver tunnel."
        }
    } else {
        do { $brokerPort = Get-FreePort } while ($brokerPort -eq $namesrvPort)
        Invoke-Remote "mkdir -p '$remoteDir'; docker network create '$network'" | Out-Null
        $config = "brokerClusterName=DefaultCluster`nbrokerName=broker-a`nbrokerId=0`nbrokerIP1=127.0.0.1`nlistenPort=$brokerPort`nautoCreateTopicEnable=true`n"
        $config | ssh -o BatchMode=yes $SshTarget "cat > '$remoteDir/broker.conf'"
        if ($LASTEXITCODE -ne 0) { throw "Unable to transfer broker configuration." }
        $image = "docker.1panel.live/apache/rocketmq:5.3.1@sha256:d2b231c1b9204129e4f4dd65ec1521c81b8d6826e5f1fe8daa521dab0db5bf16"
        Invoke-Remote "docker run -d --name '$namesrv' --network '$network' --network-alias fault-namesrv --memory 512m -e 'HEAP_OPTS=-Xms128m -Xmx256m -Xmn128m -XX:MaxDirectMemorySize=128m' '$image' sh mqnamesrv" | Out-Null
        Invoke-Remote "docker run -d --name '$broker' --network '$network' --memory 1g -e 'HEAP_OPTS=-Xms256m -Xmx512m -Xmn128m -XX:MaxDirectMemorySize=256m' -v '$remoteDir/broker.conf:/home/rocketmq/broker.conf:ro' '$image' sh mqbroker -n fault-namesrv:9876 -c /home/rocketmq/broker.conf" | Out-Null
    }
    $namesrvIp = Invoke-Remote "docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' '$namesrv'"
    $brokerIp = Invoke-Remote "docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' '$broker'"
    $deadline = [DateTime]::UtcNow.AddSeconds(120)
    do {
        $ready = Invoke-Remote "docker exec '$broker' bash -c 'echo > /dev/tcp/127.0.0.1/$brokerPort' 2>/dev/null && echo ready || true"
        if ($ready -eq "ready") { break }
        Start-Sleep -Seconds 2
    } while ([DateTime]::UtcNow -lt $deadline)
    if ($ready -ne "ready") { throw "Isolated broker did not start; containers are retained." }
    $tunnel = Start-Process -FilePath "ssh" -ArgumentList @(
        "-N", "-o", "BatchMode=yes", "-o", "ExitOnForwardFailure=yes",
        "-L", "127.0.0.1:$namesrvPort`:$namesrvIp`:9876",
        "-L", "127.0.0.1:$brokerPort`:$brokerIp`:$brokerPort", $SshTarget
    ) -PassThru -WindowStyle Hidden
    Start-Sleep -Seconds 2
    if ($tunnel.HasExited) { throw "Broker test SSH tunnel did not start." }

    foreach ($name in @("ACCOUNT_ROCKETMQ_FAULT_TEST_ENABLED", "ACCOUNT_ROCKETMQ_NAMESRV_ADDR", "ACCOUNT_ROCKETMQ_FAULT_DIR", "ACCOUNT_ROCKETMQ_OCEANBASE_ENABLED")) {
        $savedEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, "Process")
    }
    if ($UseOceanBase) {
        foreach ($name in @("ONECARD_ACCOUNT_LEDGER_IT_URL", "ONECARD_ACCOUNT_LEDGER_IT_USERNAME", "ONECARD_ACCOUNT_LEDGER_IT_PASSWORD", "ONECARD_DB_IT_MIGRATION_USER", "ONECARD_DB_IT_MIGRATION_PASSWORD")) {
            if ([string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable($name, "Process"))) {
                throw "OceanBase broker test requires environment variable $name."
            }
        }
        if ($env:ONECARD_ACCOUNT_LEDGER_IT_URL -notmatch '^jdbc:mysql://127\.0\.0\.1:\d+/onecard_account_broker$') {
            throw "OceanBase broker test requires its dedicated onecard_account_broker schema."
        }
        $env:ACCOUNT_ROCKETMQ_OCEANBASE_ENABLED = "true"
    } else {
        $env:ACCOUNT_ROCKETMQ_OCEANBASE_ENABLED = "false"
    }
    $env:ACCOUNT_ROCKETMQ_FAULT_TEST_ENABLED = "true"
    $env:ACCOUNT_ROCKETMQ_NAMESRV_ADDR = "127.0.0.1:$namesrvPort"
    $env:ACCOUNT_ROCKETMQ_FAULT_DIR = $coordination
    $maven = Join-Path (Resolve-Path (Join-Path $PSScriptRoot "..")) "mvnw.cmd"
    $arguments = "/c `"`"$maven`" --batch-mode --no-transfer-progress -pl services/onecard-account-service -am -Dtest=AccountOutboxRelayRocketMqIntegrationTest#retriesAfterRealBrokerOutageAndDeliversTheStoredEvent -Dsurefire.failIfNoSpecifiedTests=false test`""
    $testProcess = Start-Process -FilePath "cmd.exe" -ArgumentList $arguments -PassThru -WindowStyle Hidden `
        -WorkingDirectory (Split-Path $PSScriptRoot -Parent) `
        -RedirectStandardOutput (Join-Path $outputDir "test.log") -RedirectStandardError (Join-Path $outputDir "test-error.log")
    Wait-Marker "ready" 180
    Invoke-Remote "docker stop -t 10 '$broker'" | Out-Null
    New-Item -ItemType File -Path (Join-Path $coordination "broker-stopped") | Out-Null
    Wait-Marker "failure-observed" 90
    Invoke-Remote "docker start '$broker'" | Out-Null
    $deadline = [DateTime]::UtcNow.AddSeconds(120)
    do {
        $ready = Invoke-Remote "docker exec '$broker' bash -c 'echo > /dev/tcp/127.0.0.1/$brokerPort' 2>/dev/null && echo ready || true"
        if ($ready -eq "ready") { break }
        Start-Sleep -Seconds 2
    } while ([DateTime]::UtcNow -lt $deadline)
    if ($ready -ne "ready") { throw "Isolated broker did not recover; container is retained." }
    Start-Sleep -Seconds 5
    New-Item -ItemType File -Path (Join-Path $coordination "broker-restarted") | Out-Null
    if (-not $testProcess.WaitForExit(600000)) { throw "Broker recovery test did not finish in time." }
    if ($testProcess.ExitCode -ne 0) { throw "Broker recovery test failed; see test logs." }
    @(
        "# Stage 2 Real Broker Outage Test",
        "",
        "- Isolated nameserver: $namesrv; broker: $broker; Docker network: $network.",
        "- Broker stopped after producer warmup; relay persisted a failed attempt with a retry time, and at least 20 more account credits committed while it was down.",
        "- Writing continued during broker recovery, with relay and writes running concurrently. All 101 credit events were published and received with their stable event IDs; the account balance was checked.",
        "- A test-only transactional inbox verified duplicate delivery and failures before and after consumer commit produced one local effect; real business consumers require their own verification.",
        "- Existing services and data were not stopped or removed; isolated containers remain available.",
        "- Outbox database: $(if ($UseOceanBase) { 'isolated OceanBase' } else { 'H2' })."
    ) | Set-Content -LiteralPath (Join-Path $outputDir "report.md")
    Write-Output "Broker outage test passed: $outputDir"
} finally {
    if ($testProcess -and -not $testProcess.HasExited) {
        & taskkill.exe /PID $testProcess.Id /T /F 2>$null | Out-Null
        $testProcess.WaitForExit()
    }
    if ($tunnel -and -not $tunnel.HasExited) { Stop-Process -Id $tunnel.Id -Force -ErrorAction SilentlyContinue }
    foreach ($logName in @("test.log", "test-error.log")) {
        $logPath = Join-Path $outputDir $logName
        if (Test-Path -LiteralPath $logPath) {
            $content = [IO.File]::ReadAllText($logPath)
            foreach ($name in @("ONECARD_ACCOUNT_LEDGER_IT_PASSWORD", "ONECARD_DB_IT_MIGRATION_PASSWORD")) {
                $password = [Environment]::GetEnvironmentVariable($name, "Process")
                if ($password) { $content = $content.Replace($password, "[REDACTED]") }
            }
            $content = [regex]::Replace($content, '(?i)(\bBearer\s+)[A-Za-z0-9._~+/-]+=*', '$1[REDACTED]')
            [IO.File]::WriteAllText($logPath, $content)
        }
    }
    foreach ($name in $savedEnvironment.Keys) { [Environment]::SetEnvironmentVariable($name, $savedEnvironment[$name], "Process") }
    if ($broker) { ssh -o BatchMode=yes $SshTarget "docker start '$broker' >/dev/null 2>&1 || true" 2>$null | Out-Null }
}
