$ErrorActionPreference = "Stop"

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$suffix = [guid]::NewGuid().ToString("N").Substring(0, 12)
$outputDirectory = Join-Path $repoRoot "artifacts/device-phase5-broker-fault-$suffix"
$coordinationDirectory = Join-Path $outputDirectory "coordination"
$brokerConfiguration = Join-Path $outputDirectory "broker.conf"
$mavenCommand = Join-Path $outputDirectory "run-integration-tests.ps1"
$mavenExitCodeFile = Join-Path $outputDirectory "maven-exit-code.txt"
$network = "onecard-device-fault-$suffix"
$namesrv = "onecard-device-fault-namesrv-$suffix"
$broker = "onecard-device-fault-broker-$suffix"
$image = "docker.1panel.live/apache/rocketmq:5.3.1@sha256:d2b231c1b9204129e4f4dd65ec1521c81b8d6826e5f1fe8daa521dab0db5bf16"
$maven = Join-Path $repoRoot "mvnw.cmd"
$savedEnvironment = @{}
$testProcess = $null
$exitCode = 0
$networkCreated = $false
$namesrvCreated = $false
$brokerCreated = $false
$cleanupSucceeded = $true
$testStartedAt = $null
$brokerStoppedAt = $null
$brokerRestartedAt = $null
$deliveryConfirmedAt = $null
$reportPath = Join-Path $outputDirectory "report.md"

function Get-FreePort {
    $listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
    $listener.Start()
    $port = $listener.LocalEndpoint.Port
    $listener.Stop()
    return $port
}

function Invoke-Docker([string[]] $Arguments) {
    $result = & docker @Arguments 2>&1
    if ($LASTEXITCODE -ne 0) {
        throw "Docker command failed: docker $($Arguments -join ' ')`n$($result | Out-String)"
    }
    return ($result | Out-String).Trim()
}

function Test-TcpPort([int] $Port) {
    $client = [Net.Sockets.TcpClient]::new()
    try {
        $connection = $client.ConnectAsync("127.0.0.1", $Port)
        return $connection.Wait(1000) -and $client.Connected
    } catch {
        return $false
    } finally {
        $client.Dispose()
    }
}

function Wait-TcpPort([int] $Port, [int] $TimeoutSeconds) {
    $deadline = [DateTime]::UtcNow.AddSeconds($TimeoutSeconds)
    while ([DateTime]::UtcNow -lt $deadline) {
        if (Test-TcpPort $Port) { return }
        Start-Sleep -Milliseconds 500
    }
    throw "Timed out waiting for RocketMQ port $Port."
}

function Wait-BrokerRegistration([int] $TimeoutSeconds) {
    $deadline = [DateTime]::UtcNow.AddSeconds($TimeoutSeconds)
    while ([DateTime]::UtcNow -lt $deadline) {
        try {
            $result = & docker exec $broker sh mqadmin clusterList -n fault-namesrv:9876 2>$null
            $commandExitCode = $LASTEXITCODE
        } catch {
            $result = @()
            $commandExitCode = 1
        }
        if ($commandExitCode -eq 0 -and (($result | Out-String) -match "DeviceFaultCluster")) {
            return
        }
        Start-Sleep -Seconds 1
    }
    throw "RocketMQ broker did not register with the nameserver within $TimeoutSeconds seconds."
}

function Wait-Marker([string] $Name, [int] $TimeoutSeconds) {
    $marker = Join-Path $coordinationDirectory $Name
    $deadline = [DateTime]::UtcNow.AddSeconds($TimeoutSeconds)
    while (-not (Test-Path -LiteralPath $marker)) {
        if ($testProcess.HasExited) {
            throw "Integration test exited before marker '$Name'. See $outputDirectory."
        }
        if ([DateTime]::UtcNow -ge $deadline) {
            throw "Timed out waiting for marker '$Name'. See $outputDirectory."
        }
        Start-Sleep -Milliseconds 250
        $testProcess.Refresh()
    }
}

function Assert-PassingTestReport([string] $ReportFile) {
    if (-not (Test-Path -LiteralPath $ReportFile)) {
        throw "Expected Surefire report was not written: $ReportFile"
    }
    [xml]$report = [IO.File]::ReadAllText($ReportFile)
    $suite = $report.testsuite
    $suiteFailed = $null -eq $suite -or [int]$suite.tests -lt 1 -or [int]$suite.errors -ne 0 -or
            [int]$suite.failures -ne 0 -or [int]$suite.skipped -ne 0
    if ($suiteFailed) {
        throw "Surefire suite did not pass without skips: $ReportFile"
    }
}

try {
    New-Item -ItemType Directory -Path $coordinationDirectory -Force | Out-Null
    $namesrvPort = Get-FreePort
    do { $brokerPort = Get-FreePort } while ($brokerPort -eq $namesrvPort)
    $brokerConfigText = @"
brokerClusterName=DeviceFaultCluster
brokerName=broker-a
brokerId=0
brokerIP1=127.0.0.1
listenPort=$brokerPort
autoCreateTopicEnable=true
flushDiskType=ASYNC_FLUSH
"@
    [IO.File]::WriteAllText($brokerConfiguration, $brokerConfigText)

    $null = Invoke-Docker @("network", "create", $network)
    $networkCreated = $true
    $null = Invoke-Docker @(
        "run", "-d", "--name", $namesrv, "--network", $network, "--network-alias", "fault-namesrv",
        "--memory", "512m", "--publish", "127.0.0.1:${namesrvPort}:9876",
        "-e", "HEAP_OPTS=-Xms128m -Xmx256m -Xmn128m -XX:MaxDirectMemorySize=128m",
        $image, "sh", "mqnamesrv"
    )
    $namesrvCreated = $true
    $null = Invoke-Docker @(
        "run", "-d", "--name", $broker, "--network", $network, "--memory", "1g",
        "--publish", "127.0.0.1:${brokerPort}:${brokerPort}",
        "--mount", "type=bind,source=$brokerConfiguration,target=/home/rocketmq/broker.conf,readonly",
        "-e", "HEAP_OPTS=-Xms256m -Xmx512m -Xmn128m -XX:MaxDirectMemorySize=256m",
        $image, "sh", "mqbroker", "-n", "fault-namesrv:9876", "-c", "/home/rocketmq/broker.conf"
    )
    $brokerCreated = $true
    Wait-TcpPort $namesrvPort 90
    Wait-TcpPort $brokerPort 120
    Wait-BrokerRegistration 90

    foreach ($name in @("DEVICE_OUTBOX_FAULT_TEST_ENABLED", "DEVICE_OUTBOX_FAULT_TEST_NAMESRV_ADDR",
            "DEVICE_OUTBOX_FAULT_TEST_TOPIC", "DEVICE_OUTBOX_FAULT_TEST_STATE_TOPIC",
            "DEVICE_OUTBOX_FAULT_TEST_COMMAND_TOPIC", "DEVICE_OUTBOX_FAULT_TEST_COORDINATION_DIR",
            "DEVICE_EVENT_ROCKETMQ_TEST_ENABLED", "DEVICE_EVENT_ROCKETMQ_TEST_NAMESRV_ADDR",
            "DEVICE_EVENT_ROCKETMQ_ACCESS_TOPIC", "DEVICE_EVENT_ROCKETMQ_VERIFICATION_TOPIC",
            "TRANSACTION_DEVICE_ROCKETMQ_TEST_ENABLED", "TRANSACTION_DEVICE_ROCKETMQ_TEST_NAMESRV_ADDR",
            "TRANSACTION_DEVICE_ROCKETMQ_TEST_TOPIC")) {
        $savedEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, "Process")
    }
    $env:DEVICE_OUTBOX_FAULT_TEST_ENABLED = "true"
    $env:DEVICE_OUTBOX_FAULT_TEST_NAMESRV_ADDR = "127.0.0.1:$namesrvPort"
    $env:DEVICE_OUTBOX_FAULT_TEST_TOPIC = "onecard-phase5-device-fault-$suffix"
    $env:DEVICE_OUTBOX_FAULT_TEST_STATE_TOPIC = "onecard-phase5-device-state-$suffix"
    $env:DEVICE_OUTBOX_FAULT_TEST_COMMAND_TOPIC = "onecard-phase5-device-command-$suffix"
    $env:DEVICE_OUTBOX_FAULT_TEST_COORDINATION_DIR = $coordinationDirectory
    $env:DEVICE_EVENT_ROCKETMQ_TEST_ENABLED = "true"
    $env:DEVICE_EVENT_ROCKETMQ_TEST_NAMESRV_ADDR = "127.0.0.1:$namesrvPort"
    $env:DEVICE_EVENT_ROCKETMQ_ACCESS_TOPIC = "onecard-phase5-device-access-$suffix"
    $env:DEVICE_EVENT_ROCKETMQ_VERIFICATION_TOPIC = "onecard-phase5-device-verification-$suffix"
    $env:TRANSACTION_DEVICE_ROCKETMQ_TEST_ENABLED = "true"
    $env:TRANSACTION_DEVICE_ROCKETMQ_TEST_NAMESRV_ADDR = "127.0.0.1:$namesrvPort"
    $env:TRANSACTION_DEVICE_ROCKETMQ_TEST_TOPIC = "onecard-phase5-device-consumption-$suffix"
    foreach ($topic in @($env:DEVICE_OUTBOX_FAULT_TEST_TOPIC, $env:DEVICE_EVENT_ROCKETMQ_ACCESS_TOPIC,
            $env:DEVICE_OUTBOX_FAULT_TEST_STATE_TOPIC, $env:DEVICE_OUTBOX_FAULT_TEST_COMMAND_TOPIC,
            $env:DEVICE_EVENT_ROCKETMQ_VERIFICATION_TOPIC, $env:TRANSACTION_DEVICE_ROCKETMQ_TEST_TOPIC)) {
        $null = Invoke-Docker @("exec", $broker, "sh", "mqadmin", "updateTopic", "-n", "fault-namesrv:9876",
                "-c", "DeviceFaultCluster", "-t", $topic, "-r", "4", "-w", "4")
    }

    $testLog = Join-Path $outputDirectory "test.log"
    $testErrorLog = Join-Path $outputDirectory "test-error.log"
    [IO.File]::WriteAllLines($mavenCommand, @(
        "`$mavenArgs = @('--batch-mode', '--no-transfer-progress', '-pl', 'services/onecard-device-service,services/onecard-access-service,services/onecard-transaction-service', '-am', '-Dtest=DeviceOutboxRelayRocketMqIntegrationTest,DeviceEventInboxRocketMqIntegrationTest,DeviceConsumptionRocketMqIntegrationTest', '-Dsurefire.failIfNoSpecifiedTests=false', 'clean', 'test')",
        "& '$maven' @mavenArgs",
        '$mavenExitCode = $LASTEXITCODE',
        "[IO.File]::WriteAllText('$mavenExitCodeFile', `$mavenExitCode.ToString())",
        'exit $mavenExitCode'
    ), [Text.Encoding]::ASCII)
    $testStartedAt = [DateTimeOffset]::Now
    $testProcess = Start-Process -FilePath "powershell.exe" `
        -ArgumentList @("-NoProfile", "-ExecutionPolicy", "Bypass", "-File", $mavenCommand) -PassThru `
        -WindowStyle Hidden -WorkingDirectory $repoRoot `
        -RedirectStandardOutput $testLog -RedirectStandardError $testErrorLog

    Wait-Marker "ready" 180
    $null = Invoke-Docker @("stop", "-t", "5", $broker)
    $brokerStoppedAt = [DateTimeOffset]::Now
    [IO.File]::WriteAllText((Join-Path $coordinationDirectory "broker-stopped"), "ready")
    Wait-Marker "failure-observed" 90
    $null = Invoke-Docker @("start", $broker)
    Wait-TcpPort $brokerPort 120
    Start-Sleep -Seconds 3
    $brokerRestartedAt = [DateTimeOffset]::Now
    [IO.File]::WriteAllText((Join-Path $coordinationDirectory "broker-restarted"), "ready")

    if (-not $testProcess.WaitForExit(600000)) {
        throw "Device outbox broker fault test timed out. See $outputDirectory."
    }
    if (-not (Test-Path -LiteralPath $mavenExitCodeFile)) {
        throw "Maven did not write its exit code. See $outputDirectory."
    }
    $testExitCode = [int]::Parse([IO.File]::ReadAllText($mavenExitCodeFile).Trim())
    if ($testExitCode -ne 0) {
        $testOutputTail = (Get-Content $testLog -Tail 30 | Out-String).Trim()
        throw "Maven exited with code $testExitCode. Last output:`n$testOutputTail"
    }
    Assert-PassingTestReport (Join-Path $repoRoot "services/onecard-device-service/target/surefire-reports/TEST-com.onecard.device.DeviceOutboxRelayRocketMqIntegrationTest.xml")
    Assert-PassingTestReport (Join-Path $repoRoot "services/onecard-access-service/target/surefire-reports/TEST-com.onecard.access.DeviceEventInboxRocketMqIntegrationTest.xml")
    Assert-PassingTestReport (Join-Path $repoRoot "services/onecard-transaction-service/target/surefire-reports/TEST-com.onecard.transaction.DeviceConsumptionRocketMqIntegrationTest.xml")
    if (-not (Test-Path -LiteralPath (Join-Path $coordinationDirectory "delivery-confirmed"))) {
        throw "Device outbox relay did not confirm delivery after broker recovery. See $outputDirectory."
    }

    $deliveryConfirmedAt = [DateTimeOffset]::Now
    $deliveryResult = [IO.File]::ReadAllText((Join-Path $coordinationDirectory "delivery-confirmed"))
    $deliveryResult = $deliveryResult.Replace("`r", "").Replace("`n", ", ")
    $commit = (& git -C $repoRoot rev-parse --short HEAD).Trim()
    $worktreeDirty = -not [string]::IsNullOrWhiteSpace((& git -C $repoRoot status --porcelain | Out-String).Trim())
    $recoverySeconds = ($deliveryConfirmedAt - $brokerRestartedAt).TotalSeconds.ToString("F1")
    @(
        "# Device Outbox Broker Fault Smoke",
        "",
        "- Result: PASS",
        "- Commit: $commit",
        "- Worktree dirty when run: $worktreeDirty",
        "- Test started: $($testStartedAt.ToString('o'))",
        "- Broker stopped: $($brokerStoppedAt.ToString('o'))",
        "- Broker restarted: $($brokerRestartedAt.ToString('o'))",
        "- Delivery confirmed: $($deliveryConfirmedAt.ToString('o'))",
        "- Recovery time after broker restart: $recoverySeconds seconds",
        "- Broker image: $image",
        "- Nameserver and broker ports were bound to 127.0.0.1 only.",
        "- Failure injection: broker container stopped after producer and consumer were ready.",
        "- Expected: the event remains PENDING with a persisted failed attempt, then reaches PUBLISHED after broker restart.",
        "- Actual: $deliveryResult; one message was received with its original message key, payload, and tenant/device metadata.",
        "- Access and verification consumers received messages from separate topics; a repeated ACCESS event was acknowledged without a second inbox row. All three gated Surefire suites ran without skips.",
        "- The transaction consumer retried one synthetic downstream failure, then processed a duplicate with the same operationId without a second debit call.",
        "- A synthetic consumption event exhausted the integration consumer's one retry and arrived on its consumer-group DLQ with the original key and body. An audited replay read the broker-held body, completed the inbox operation, and a second idempotency key returned DUPLICATE without a second transaction submission.",
        "- The production consumption consumer uses a configurable finite retry limit (default 16, allowed range 1-100), 8 worker threads, and a 64-message per-queue pull cache.",
        "- The test used the service test-profile H2 database and synthetic data.",
        "- Test logs: test.log and test-error.log."
    ) | Set-Content -LiteralPath $reportPath
    Write-Output "Device outbox broker fault smoke passed. Report: $outputDirectory\report.md"
} catch {
    $exitCode = 1
    Write-Output "Device outbox broker fault smoke failed. Details: $outputDirectory"
    Write-Output $_
    if ($brokerCreated) { & docker logs $broker 2>&1 | Set-Content -LiteralPath (Join-Path $outputDirectory "broker.log") }
    if ($namesrvCreated) { & docker logs $namesrv 2>&1 | Set-Content -LiteralPath (Join-Path $outputDirectory "namesrv.log") }
    if (-not (Test-Path -LiteralPath $reportPath)) {
        @(
            "# Device Outbox Broker Fault Smoke",
            "",
            "- Result: FAIL",
            "- Commit: $((& git -C $repoRoot rev-parse --short HEAD).Trim())",
            "- Failure injection: broker container stopped after producer and consumer were ready.",
            "- Failure details: $_",
            "- Test logs and container logs: $outputDirectory"
        ) | Set-Content -LiteralPath $reportPath
    }
} finally {
    if ($testProcess -and -not $testProcess.HasExited) {
        & taskkill.exe /PID $testProcess.Id /T /F 2>$null | Out-Null
        $testProcess.WaitForExit()
    }
    if ($brokerCreated) {
        & docker rm --force $broker 2>$null | Out-Null
        if ($LASTEXITCODE -ne 0) { $cleanupSucceeded = $false }
    }
    if ($namesrvCreated) {
        & docker rm --force $namesrv 2>$null | Out-Null
        if ($LASTEXITCODE -ne 0) { $cleanupSucceeded = $false }
    }
    if ($networkCreated) {
        & docker network rm $network 2>$null | Out-Null
        if ($LASTEXITCODE -ne 0) { $cleanupSucceeded = $false }
    }
    foreach ($name in $savedEnvironment.Keys) {
        [Environment]::SetEnvironmentVariable($name, $savedEnvironment[$name], "Process")
    }
    if (Test-Path -LiteralPath $reportPath) {
        $cleanupStatus = if ($cleanupSucceeded) { "PASS" } else { "FAILED" }
        Add-Content -LiteralPath $reportPath -Value "- Cleanup: $cleanupStatus"
    }
    if (-not $cleanupSucceeded) { $exitCode = 1 }
}

exit $exitCode
