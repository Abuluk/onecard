param(
    [ValidateRange(0, 65535)]
    [int] $BrokerPort = 0,
    [ValidateRange(0, 65535)]
    [int] $NameserverPort = 0
)

$ErrorActionPreference = "Stop"
$repositoryRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$runId = [guid]::NewGuid().ToString("N").Substring(0, 12)
$network = "onecard-phase6-e2e-$runId"
$nameserver = "onecard-phase6-namesrv-$runId"
$broker = "onecard-phase6-broker-$runId"
$temporaryDirectory = Join-Path $env:TEMP "onecard-phase6-e2e-$runId"
$brokerConfiguration = Join-Path $temporaryDirectory "broker.conf"
$diagnosticPath = Join-Path $temporaryDirectory "phase6-mq-diagnostic.txt"
$brokerImage = "docker.1panel.live/apache/rocketmq:5.3.1@sha256:d2b231c1b9204129e4f4dd65ec1521c81b8d6826e5f1fe8daa521dab0db5bf16"
$savedEnabled = [Environment]::GetEnvironmentVariable("PHASE6_E2E_ENABLED", "Process")
$savedCapacityEnabled = [Environment]::GetEnvironmentVariable("PHASE6_CAPACITY_ENABLED", "Process")
$savedNameserver = [Environment]::GetEnvironmentVariable("PHASE6_E2E_NAMESRV_ADDR", "Process")
$savedDiagnosticPath = [Environment]::GetEnvironmentVariable("PHASE6_E2E_DIAGNOSTIC_PATH", "Process")
$networkCreated = $false
$nameserverCreated = $false
$brokerCreated = $false

function Get-FreeLoopbackPort {
    for ($attempt = 1; $attempt -le 200; $attempt++) {
        $port = Get-Random -Minimum 20000 -Maximum 45000
        $listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, $port)
        try {
            $listener.Start()
            $listener.Stop()
            return $port
        } catch {
            $listener.Stop()
        }
    }
    throw "Unable to reserve a loopback port for the Phase 6 broker smoke."
}

function Test-DockerPort([int] $Port) {
    $connection = [Net.Sockets.TcpClient]::new()
    try {
        $connect = $connection.BeginConnect("127.0.0.1", $Port, $null, $null)
        if (-not $connect.AsyncWaitHandle.WaitOne(100)) { return $false }
        $connection.EndConnect($connect)
        return $true
    } catch {
        return $false
    } finally {
        $connection.Dispose()
    }
}

try {
    if ($BrokerPort -eq 0) {
        do { $BrokerPort = Get-FreeLoopbackPort }
        while ($BrokerPort -lt 10002 -or (Test-DockerPort ($BrokerPort - 2)))
    }
    if ($NameserverPort -eq 0) { $NameserverPort = Get-FreeLoopbackPort }
    $brokerVipPort = $BrokerPort - 2
    if ($BrokerPort -eq $NameserverPort) { throw "Broker and nameserver ports must differ." }
    $brokerPortUsed = Test-DockerPort $BrokerPort
    $brokerVipPortUsed = Test-DockerPort $brokerVipPort
    $nameserverPortUsed = Test-DockerPort $NameserverPort
    if ($brokerPortUsed -or $brokerVipPortUsed -or $nameserverPortUsed) {
        throw "A selected loopback port is already in use. Supply different -BrokerPort and -NameserverPort values."
    }

    New-Item -ItemType Directory -Path $temporaryDirectory | Out-Null
    @(
        "brokerClusterName=DefaultCluster",
        "brokerName=broker-a",
        "brokerId=0",
        "brokerIP1=127.0.0.1",
        "listenPort=$BrokerPort",
        "autoCreateTopicEnable=true",
        "deleteWhen=04",
        "fileReservedTime=24",
        "flushDiskType=SYNC_FLUSH"
    ) | Set-Content -LiteralPath $brokerConfiguration -Encoding ascii

    docker network create $network | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Unable to create the isolated Phase 6 network." }
    $networkCreated = $true

    docker run --detach --name $nameserver --network $network --network-alias phase6-namesrv `
        --publish "127.0.0.1:${NameserverPort}:9876" --memory 512m `
        --env "HEAP_OPTS=-Xms128m -Xmx256m -Xmn128m -XX:MaxDirectMemorySize=128m" `
        $brokerImage sh mqnamesrv | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Unable to start the isolated RocketMQ nameserver." }
    $nameserverCreated = $true

    docker run --detach --name $broker --network $network `
        --publish "127.0.0.1:${BrokerPort}:${BrokerPort}" `
        --publish "127.0.0.1:${brokerVipPort}:${brokerVipPort}" --memory 1g `
        --env "HEAP_OPTS=-Xms256m -Xmx512m -Xmn128m -XX:MaxDirectMemorySize=256m" `
        --volume "${brokerConfiguration}:/tmp/broker.conf:ro" $brokerImage `
        sh mqbroker -n phase6-namesrv:9876 -c /tmp/broker.conf | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Unable to start the isolated RocketMQ broker." }
    $brokerCreated = $true

    $brokerReady = $false
    $startupDeadline = [DateTime]::UtcNow.AddMinutes(2)
    while ([DateTime]::UtcNow -lt $startupDeadline) {
        docker exec $broker bash -c "echo > /dev/tcp/127.0.0.1/$BrokerPort" 2>$null | Out-Null
        if ($LASTEXITCODE -eq 0) {
            $brokerReady = $true
            break
        }
        Start-Sleep -Seconds 2
    }
    if (-not $brokerReady) {
        docker logs --tail 80 $broker
        throw "The isolated RocketMQ broker did not become ready."
    }

    [Environment]::SetEnvironmentVariable("PHASE6_E2E_ENABLED", "true", "Process")
    [Environment]::SetEnvironmentVariable("PHASE6_CAPACITY_ENABLED", "true", "Process")
    [Environment]::SetEnvironmentVariable("PHASE6_E2E_NAMESRV_ADDR", "127.0.0.1:$NameserverPort", "Process")
    [Environment]::SetEnvironmentVariable("PHASE6_E2E_DIAGNOSTIC_PATH", $diagnosticPath, "Process")
    Push-Location $repositoryRoot
    try {
        & .\mvnw.cmd --batch-mode --no-transfer-progress -pl tests/phase6-e2e -am `
            "-Dtest=Phase6SystemIntegrationTest" "-Dsurefire.failIfNoSpecifiedTests=false" test
        if ($LASTEXITCODE -ne 0) {
            if (Test-Path -LiteralPath $diagnosticPath) {
                $diagnosticValues = Get-Content -LiteralPath $diagnosticPath
                docker exec $broker sh mqadmin queryMsgByKey -n phase6-namesrv:9876 `
                    -t $diagnosticValues[0] -k $diagnosticValues[1] 2>&1
                docker exec $broker sh mqadmin consumerProgress -n phase6-namesrv:9876 `
                    -g $diagnosticValues[2] 2>&1
            }
            docker logs --tail 120 $nameserver 2>&1
            docker logs --tail 160 $broker 2>&1
            throw "The Phase 6 integrated E2E test failed."
        }
    } finally {
        Pop-Location
    }
} finally {
    [Environment]::SetEnvironmentVariable("PHASE6_E2E_ENABLED", $savedEnabled, "Process")
    [Environment]::SetEnvironmentVariable("PHASE6_CAPACITY_ENABLED", $savedCapacityEnabled, "Process")
    [Environment]::SetEnvironmentVariable("PHASE6_E2E_NAMESRV_ADDR", $savedNameserver, "Process")
    [Environment]::SetEnvironmentVariable("PHASE6_E2E_DIAGNOSTIC_PATH", $savedDiagnosticPath, "Process")
    if ($brokerCreated) { docker rm --force $broker 2>$null | Out-Null }
    if ($nameserverCreated) { docker rm --force $nameserver 2>$null | Out-Null }
    if ($networkCreated) { docker network rm $network 2>$null | Out-Null }
    $resolvedTemporaryDirectory = [IO.Path]::GetFullPath($temporaryDirectory)
    $resolvedTempRoot = [IO.Path]::GetFullPath($env:TEMP)
    $temporaryDirectoryIsOwned = $resolvedTemporaryDirectory.StartsWith(
        $resolvedTempRoot + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)
    if ($temporaryDirectoryIsOwned -and (Test-Path -LiteralPath $resolvedTemporaryDirectory)) {
        Remove-Item -LiteralPath $resolvedTemporaryDirectory -Recurse -Force
    }
}
