param(
    [string] $DockerHost = "ssh://admin1@192.168.0.41",
    [string] $SshTarget = "admin1@192.168.0.41",
    [Parameter(Mandatory = $true)]
    [string] $PerformanceData,
    [ValidatePattern('^[a-zA-Z0-9][a-zA-Z0-9_.-]*$')]
    [string] $AccountContainer = "onecard-dev-account-perf-phase2",
    [ValidatePattern('^[a-zA-Z0-9][a-zA-Z0-9_.-]*$')]
    [string] $RelayContainer = "onecard-dev-account-phase2",
    [ValidateRange(1, 65535)]
    [int] $ManagementPort = 9085,
    [ValidateRange(1, 100000)]
    [int] $RatePerMinute = 3200,
    [ValidateRange(1, 10000)]
    [int] $PreallocatedVus = 250,
    [ValidateRange(1, 10000)]
    [int] $MaxVus = 1000,
    [ValidatePattern("^\d+[smh]$")]
    [string] $Duration = "30m"
)

$ErrorActionPreference = "Stop"
. (Join-Path $PSScriptRoot "phase2-account-performance-auth.ps1")
. (Join-Path $PSScriptRoot "phase2-remote-retry.ps1")
. (Join-Path $PSScriptRoot "phase2-k6-summary.ps1")
if ($MaxVus -lt $PreallocatedVus) {
    throw "MaxVus must be greater than or equal to PreallocatedVus."
}
$k6Sha256 = "39c3117b6af817592dcd0ce4242105c0a7af10948c2a425306f0be8f7a8a8ab1"
$k6Archive = Join-Path $env:TEMP "onecard-k6-v2.3.0-linux-amd64.tar.gz"
if (-not (Test-Path -LiteralPath $PerformanceData -PathType Leaf)) {
    throw "The requested Phase 2 synthetic performance dataset does not exist."
}
$performanceData = (Resolve-Path -LiteralPath $PerformanceData).Path
$dataset = Get-Content -LiteralPath $performanceData -Raw | ConvertFrom-Json
$datasetAccountCount = @($dataset.accounts).Count
$datasetRefundCount = @($dataset.refundOriginals).Count

$runId = [guid]::NewGuid().ToString("N")
$remoteBase = "/home/admin1/onecard-dev/phase2"
$remoteTools = "$remoteBase/tools"
$remoteRun = "$remoteBase/runs/$runId"
$remoteCredentials = "$remoteRun/account-perf-credentials.json"
$localCredentials = Join-Path $env:TEMP "onecard-phase2-credentials-$runId.json"
$outputDirectory = Join-Path (Resolve-Path (Join-Path $PSScriptRoot "../artifacts")).Path `
    "phase2-account-performance-$runId"
$tunnel = $null
$remoteRunStarted = $false
$debitToken = $null
$creditToken = $null
$refundToken = $null

function Get-FreePort {
    $listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
    $listener.Start()
    $port = $listener.LocalEndpoint.Port
    $listener.Stop()
    return $port
}

function Get-ServiceToken([string] $ClientId, [string] $Scope, [string] $TokenUri, $ExpectedIssuer, $Secrets) {
    $response = Invoke-RestMethod -Method Post -Uri $TokenUri `
        -ContentType "application/x-www-form-urlencoded" -TimeoutSec 20 -Body @{
            grant_type = "client_credentials"
            client_id = $ClientId
            client_secret = $Secrets[$ClientId]
            scope = $Scope
        }
    $parts = $response.access_token.Split(".")
    $payload = $parts[1].Replace("-", "+").Replace("_", "/")
    $payload += "=" * ((4 - ($payload.Length % 4)) % 4)
    $claims = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($payload)) | ConvertFrom-Json
    $audiences = @($claims.aud)
    if ($claims.iss -ne $ExpectedIssuer -or
        $claims.azp -ne $ClientId -or
        $claims.exp -le [DateTimeOffset]::UtcNow.ToUnixTimeSeconds() -or
        $audiences -notcontains "onecard-account-service" -or
        $claims.scope -notmatch [regex]::Escape($Scope)) {
        throw "Keycloak returned a token that did not match the expected service authorization."
    }
    return $response.access_token
}

function Invoke-Remote([string] $Command) {
    $result = ssh -o BatchMode=yes -o ConnectTimeout=8 $SshTarget $Command 2>&1 | Out-String
    if ($LASTEXITCODE -ne 0) {
        throw "Remote Phase 2 operation failed: $($result.Trim())"
    }
    return $result.Trim()
}

function Get-RemoteAccountStats {
    $query = @'
SET SESSION ob_query_timeout = 120000000;
SELECT 'accounts', COUNT(*) FROM account_record
UNION ALL SELECT 'operations', COUNT(*) FROM account_operation
UNION ALL SELECT 'journals', COUNT(*) FROM account_journal
UNION ALL SELECT 'journal_lines', COUNT(*) FROM account_journal_line
UNION ALL SELECT 'outbox_pending', COUNT(*) FROM account_outbox WHERE delivery_status = 'PENDING'
UNION ALL SELECT 'outbox_published', COUNT(*) FROM account_outbox WHERE delivery_status = 'PUBLISHED'
UNION ALL SELECT 'outbox_manual_review', COUNT(*) FROM account_outbox WHERE delivery_status = 'MANUAL_REVIEW'
UNION ALL SELECT 'balance_mismatches', COUNT(*) FROM (
  SELECT b.account_id FROM account_balance b
  LEFT JOIN ledger_account la ON la.account_id = b.account_id
    AND la.account_type IN ('CUSTOMER_AVAILABLE', 'CUSTOMER_RESERVED')
  LEFT JOIN account_journal_line jl ON jl.ledger_account_id = la.ledger_account_id
  GROUP BY b.account_id, b.book_balance, b.available_balance, b.reserved_balance
  HAVING b.book_balance <> b.available_balance + b.reserved_balance
    OR b.available_balance <> COALESCE(SUM(CASE WHEN la.account_type = 'CUSTOMER_AVAILABLE'
      THEN jl.credit_amount - jl.debit_amount ELSE 0.00 END), 0.00)
    OR b.reserved_balance <> COALESCE(SUM(CASE WHEN la.account_type = 'CUSTOMER_RESERVED'
      THEN jl.credit_amount - jl.debit_amount ELSE 0.00 END), 0.00)
) balance_issues
UNION ALL SELECT 'unbalanced_journals', COUNT(*) FROM (
  SELECT j.journal_id FROM account_journal j
  LEFT JOIN account_journal_line l ON l.journal_id = j.journal_id
  GROUP BY j.journal_id
  HAVING COUNT(l.line_no) < 2 OR COALESCE(SUM(l.debit_amount), 0.00) <> COALESCE(SUM(l.credit_amount), 0.00)
) journal_issues;
SELECT operation_type, COUNT(*) FROM account_operation GROUP BY operation_type ORDER BY operation_type;
'@
    $queryPath = Join-Path $outputDirectory "account-stats.sql"
    [IO.File]::WriteAllText($queryPath, $query, [Text.UTF8Encoding]::new($false))
    try {
        scp $queryPath ("${SshTarget}:$remoteRun/account-stats.sql") | Out-Null
        if ($LASTEXITCODE -ne 0) {
            throw "Unable to transfer the account summary query."
        }
        return Invoke-Remote "docker exec -i onecard-dev-onecard-oceanbase-1 obclient -h 127.0.0.1 -u root@onecard -P 2881 onecard_account_perf < '$remoteRun/account-stats.sql'"
    } finally {
        Remove-Item -LiteralPath $queryPath -Force -ErrorAction SilentlyContinue
    }
}

try {
    New-Item -ItemType Directory -Path $outputDirectory -Force | Out-Null
    $accountJar = (Invoke-Remote "docker exec $AccountContainer sha256sum /app/app.jar").Split(' ')[0]
    $relayJar = (Invoke-Remote "docker exec $RelayContainer sha256sum /app/app.jar").Split(' ')[0]
    if ($accountJar -notmatch '^[a-f0-9]{64}$' -or $accountJar -ne $relayJar) {
        throw "API and relay JARs differ; deploy the same artifact before testing."
    }
    @("account=$AccountContainer", "relay=$RelayContainer", "jar_sha256=$accountJar") |
        Set-Content -LiteralPath (Join-Path $outputDirectory "runtime.txt")
    $archiveHash = (Get-FileHash -LiteralPath $k6Archive -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($archiveHash -ne $k6Sha256) {
        throw "The local k6 2.3.0 archive is absent or does not match the pinned SHA-256."
    }

    $credentialJson = Invoke-Remote "cat $remoteBase/credentials/client-secrets.json"
    $clientSecrets = $credentialJson | ConvertFrom-Json -AsHashtable
    $accountIssuer = (Invoke-Remote "docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' $AccountContainer | sed -n 's/^OIDC_ISSUER_URI=//p'").Trim()
    $keycloakContainer = Resolve-Phase2KeycloakContainer $accountIssuer
    $expectedIssuer = $accountIssuer.TrimEnd("/")
    $keycloakIp = (Invoke-Remote "docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' $keycloakContainer").Trim()
    $accountIp = (Invoke-Remote "docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' $AccountContainer").Trim()
    if (-not $keycloakIp -or -not $accountIp) {
        throw "The account container or its matching Keycloak is not running on the private network."
    }
    $contextName = "onecard-phase2-perf-context-$runId"
    docker context create $contextName --docker "host=$DockerHost" | Out-Null
    if ($LASTEXITCODE -ne 0) {
        throw "Unable to create the remote Docker context for resource sampling."
    }
    try {
        $networkName = docker --context $contextName inspect -f `
        '{{range $name, $value := .NetworkSettings.Networks}}{{$name}}{{end}}' $AccountContainer
        if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace($networkName)) {
            throw "Unable to resolve the Phase 2 container network."
        }
    } finally {
        docker context rm --force $contextName | Out-Null
    }

    $localKeycloakPort = Get-FreePort
    $keycloakForward = "127.0.0.1:$localKeycloakPort`:$keycloakIp`:8080"
    $tunnel = Start-Process -FilePath "ssh" -ArgumentList @(
        "-N", "-o", "BatchMode=yes", "-o", "ExitOnForwardFailure=yes",
        "-L", $keycloakForward, $SshTarget
    ) -PassThru -WindowStyle Hidden
    $tokenUri = "http://127.0.0.1:$localKeycloakPort/realms/onecard-dev/protocol/openid-connect/token"
    $tunnelReady = $false
    for ($attempt = 0; $attempt -lt 40; $attempt++) {
        if ($tunnel.HasExited) {
            throw "The SSH token tunnel exited before becoming ready."
        }
        try {
            $discovery = Invoke-RestMethod -Uri "http://127.0.0.1:$localKeycloakPort/realms/onecard-dev/.well-known/openid-configuration" -TimeoutSec 3
            if ($discovery.issuer -eq $expectedIssuer) {
                $tunnelReady = $true
                break
            }
        } catch {
            Start-Sleep -Milliseconds 250
        }
    }
    if (-not $tunnelReady) {
        throw "The SSH token tunnel did not expose the issuer configured by the account container."
    }

    $debitToken = Get-ServiceToken "onecard-transaction-to-account" `
        "onecard.account.funds.debit" $tokenUri $expectedIssuer $clientSecrets
    $creditToken = Get-ServiceToken "onecard-payment-adapter-to-account" `
        "onecard.account.funds.credit" $tokenUri $expectedIssuer $clientSecrets
    $refundToken = Get-ServiceToken "onecard-payment-adapter-to-account" `
        "onecard.account.funds.reverse" $tokenUri $expectedIssuer $clientSecrets
    $issuerUri = [Uri]$expectedIssuer
    $remoteTokenUri = "$($issuerUri.Scheme)://$keycloakIp`:$($issuerUri.Port)/realms/onecard-dev/protocol/openid-connect/token"
    $remoteDiscovery = Invoke-Remote "curl --fail --silent --show-error --max-time 5 '$($issuerUri.Scheme)://$keycloakIp`:$($issuerUri.Port)/realms/onecard-dev/.well-known/openid-configuration'" |
        ConvertFrom-Json
    if ($remoteDiscovery.issuer -ne $expectedIssuer) {
        throw "The server cannot reach the account container's Keycloak issuer for token renewal."
    }
    $renewalCredentials = @{
        tokenUrl = $remoteTokenUri
        clients = @{
            debit = @{
                clientId = "onecard-transaction-to-account"
                clientSecret = $clientSecrets["onecard-transaction-to-account"]
                scope = "onecard.account.funds.debit"
            }
            credit = @{
                clientId = "onecard-payment-adapter-to-account"
                clientSecret = $clientSecrets["onecard-payment-adapter-to-account"]
                scope = "onecard.account.funds.credit"
            }
            refund = @{
                clientId = "onecard-payment-adapter-to-account"
                clientSecret = $clientSecrets["onecard-payment-adapter-to-account"]
                scope = "onecard.account.funds.reverse"
            }
        }
    }
    [IO.File]::WriteAllText($localCredentials, ($renewalCredentials | ConvertTo-Json -Depth 5 -Compress), [Text.UTF8Encoding]::new($false))
    Stop-Process -Id $tunnel.Id -Force -ErrorAction SilentlyContinue
    $tunnel = $null

    $localAccountPort = Get-FreePort
    $accountForward = "127.0.0.1:$localAccountPort`:$accountIp`:8082"
    $tunnel = Start-Process -FilePath "ssh" -ArgumentList @(
        "-N", "-o", "BatchMode=yes", "-o", "ExitOnForwardFailure=yes",
        "-L", $accountForward, $SshTarget
    ) -PassThru -WindowStyle Hidden
    $preflight = $null
    for ($attempt = 0; $attempt -lt 40; $attempt++) {
        if ($tunnel.HasExited) {
            throw "The SSH account preflight tunnel exited before becoming ready."
        }
        try {
            $preflight = Invoke-WebRequest -Method Post `
                -Uri "http://127.0.0.1:$localAccountPort/api/account/internal/v1/funds/debits" `
                -Headers @{ Authorization = "Bearer $debitToken" } `
                -ContentType "application/json" -Body "{}" -SkipHttpErrorCheck -TimeoutSec 3
            break
        } catch {
            Start-Sleep -Milliseconds 250
        }
    }
    Stop-Process -Id $tunnel.Id -Force -ErrorAction SilentlyContinue
    $tunnel = $null
    if (-not $preflight -or $preflight.StatusCode -ne 400) {
        throw "The account service did not authenticate the configured debit client before load generation."
    }

    $remoteSetup = "mkdir -p '$remoteTools' '$remoteRun'; chmod 700 '$remoteBase' '$remoteTools' '$remoteBase/runs' '$remoteRun'"
    Invoke-Remote $remoteSetup | Out-Null
    scp $k6Archive ("${SshTarget}:$remoteTools/k6-v2.3.0-linux-amd64.tar.gz") | Out-Null
    if ($LASTEXITCODE -ne 0) {
        throw "Unable to transfer the verified k6 archive to the server."
    }
    scp $performanceData ("${SshTarget}:$remoteRun/account-ledger.json") | Out-Null
    if ($LASTEXITCODE -ne 0) {
        throw "Unable to transfer the synthetic performance dataset to the server."
    }
    scp (Join-Path $PSScriptRoot "../tests/performance/account-ledger.js") `
        ("${SshTarget}:$remoteRun/account-ledger.js") | Out-Null
    if ($LASTEXITCODE -ne 0) {
        throw "Unable to transfer the account-ledger k6 scenario."
    }
    scp (Join-Path $PSScriptRoot "../tests/performance/run-account-ledger-remote.sh") `
        ("${SshTarget}:$remoteRun/run-account-ledger-remote.sh") | Out-Null
    if ($LASTEXITCODE -ne 0) {
        throw "Unable to transfer the account-ledger k6 runner."
    }
    scp $localCredentials ("${SshTarget}:$remoteCredentials") | Out-Null
    if ($LASTEXITCODE -ne 0) {
        throw "Unable to transfer the protected short-lived Keycloak renewal credentials."
    }
    Remove-Item -LiteralPath $localCredentials -Force
    $prepareK6 = "if [ ! -x '$remoteTools/k6-v2.3.0-linux-amd64/k6' ]; then tar -xzf '$remoteTools/k6-v2.3.0-linux-amd64.tar.gz' -C '$remoteTools'; fi; chmod 700 '$remoteTools/k6-v2.3.0-linux-amd64/k6' '$remoteRun/run-account-ledger-remote.sh'; chmod 600 '$remoteRun/account-ledger.json' '$remoteRun/account-ledger.js' '$remoteCredentials'"
    Invoke-Remote $prepareK6 | Out-Null
    $inspectOutput = Invoke-Remote "'$remoteTools/k6-v2.3.0-linux-amd64/k6' inspect '$remoteRun/account-ledger.js'"
    $inspectOutput | Set-Content -LiteralPath (Join-Path $outputDirectory "k6-inspect.txt")

    $environmentFile = @(
        "RATE_PER_MINUTE='$RatePerMinute'"
        "DURATION='$Duration'"
        "PREALLOCATED_VUS='$PreallocatedVus'"
        "MAX_VUS='$MaxVus'"
        "ACCOUNT_PERF_AMOUNT='0.01'"
        "RUN_ID='$runId'"
    ) -join "`n"
    ($environmentFile + "`n") | ssh -o BatchMode=yes $SshTarget `
        "umask 077; cat > '$remoteRun/k6.env'; chmod 600 '$remoteRun/k6.env'"
    if ($LASTEXITCODE -ne 0) {
        throw "Unable to configure the remote k6 process."
    }

    $beforeStats = Get-RemoteAccountStats
    $beforeStats | Set-Content -LiteralPath (Join-Path $outputDirectory "database-before.txt")
    $remoteSummary = "$remoteRun/k6-summary.json"
    $remoteStdout = "$remoteRun/k6-stdout.log"
    $remoteStderr = "$remoteRun/k6-stderr.log"
    $remoteExit = "$remoteRun/k6.exit"
    $remotePid = "$remoteRun/k6.pid"
    $remoteRunner = "cd '$remoteRun'; setsid ./run-account-ledger-remote.sh '$remoteTools/k6-v2.3.0-linux-amd64/k6' '$Duration' '$RatePerMinute' 'http://${accountIp}:8082' '$remoteRun/account-ledger.json' '$remoteSummary' '$remoteStdout' '$remoteStderr' '$remoteExit' >/dev/null 2>&1 </dev/null & echo `$! > '$remotePid'"
    Invoke-Remote $remoteRunner | Out-Null
    $remoteRunStarted = $true

    $resourceLog = Join-Path $outputDirectory "resource-samples.csv"
    $outboxLog = Join-Path $outputDirectory "outbox-samples.csv"
    $outboxSamples = [Collections.Generic.List[object]]::new()
    $outboxQuery = "SELECT CONCAT(COUNT(*), ',', COALESCE(ROUND(TIMESTAMPDIFF(MICROSECOND, MIN(occurred_at), CURRENT_TIMESTAMP(6))/1000000, 3), 0)) FROM account_outbox WHERE delivery_status = 'PENDING'"
    "time,sample_started_at,host_load,host_memory,account,oceanbase,rocketmq,hikari_metrics,gc_metrics" |
        Set-Content -LiteralPath $resourceLog
    $exitCode = $null
    $lastDatabaseStats = $null
    while ($null -eq $exitCode) {
        Start-Sleep -Seconds 10
        $sampleStarted = [DateTimeOffset]::Now.ToString("o")
        $sample = Invoke-Phase2WithTransientSshRetry -Operation {
            Invoke-Remote "printf 'state='; if [ -f '$remoteExit' ]; then cat '$remoteExit'; else echo running; fi; printf 'host='; uptime; printf 'memory='; LC_ALL=C free -m | grep '^Mem:'; docker stats --no-stream --format '{{.Name}},{{.CPUPerc}},{{.MemUsage}}' $AccountContainer onecard-dev-onecard-oceanbase-1 onecard-dev-onecard-rocketmq-broker-1; printf 'hikari='; docker exec $AccountContainer wget -T 5 -q -O - http://127.0.0.1:${ManagementPort}/actuator/prometheus | grep '^hikaricp_connections_' | paste -sd ';' -; printf 'gc='; docker exec $AccountContainer wget -T 5 -q -O - http://127.0.0.1:${ManagementPort}/actuator/prometheus | grep -E '^jvm_gc_pause_seconds_(count|sum|max)' | paste -sd ';' -; printf 'outbox='; docker exec onecard-dev-onecard-oceanbase-1 obclient -h127.0.0.1 -u root@onecard -P2881 -N onecard_account_perf -e `"$outboxQuery`""
        }
        $lines = @($sample -split "`r?`n")
        $state = ($lines | Where-Object { $_ -like "state=*" } | Select-Object -First 1)
        if ($state -and $state.Substring(6).Trim() -ne "running") {
            $exitCode = [int]$state.Substring(6).Trim()
        }
        $hostSample = ($lines | Where-Object { $_ -like "host=*" } | Select-Object -First 1) -replace "^host=", ""
        $memory = ($lines | Where-Object { $_ -like "memory=*" } | Select-Object -First 1) -replace "^memory=", ""
        $containers = @($lines | Where-Object { $_ -like "$AccountContainer,*" -or $_ -like 'onecard-dev-onecard-oceanbase-1,*' -or $_ -like 'onecard-dev-onecard-rocketmq-broker-1,*' })
        $hikari = ($lines | Where-Object { $_ -like "hikari=*" } | Select-Object -First 1) -replace "^hikari=", ""
        $gc = ($lines | Where-Object { $_ -like "gc=*" } | Select-Object -First 1) -replace "^gc=", ""
        $containerValues = @{}
        foreach ($container in $containers) {
            $parts = $container.Split(",", 3)
            if ($parts.Count -eq 3) {
                $containerValues[$parts[0]] = "$($parts[1])/$($parts[2])"
            }
        }
        $timestamp = [DateTimeOffset]::Now.ToString("o")
        $outboxLine = $lines | Where-Object { $_ -like "outbox=*" } | Select-Object -First 1
        if ($outboxLine -notmatch '^outbox=(\d+),(\d+(?:\.\d+)?)$') {
            throw "Missing or invalid outbox delivery evidence."
        }
        $outboxSample = [pscustomobject]@{
            time = $timestamp
            pending = [long]$Matches[1]
            oldest_seconds = [double]::Parse($Matches[2], [Globalization.CultureInfo]::InvariantCulture)
        }
        $outboxSamples.Add($outboxSample)
        $outboxSample | Export-Csv -LiteralPath $outboxLog -NoTypeInformation -Append
        [pscustomobject]@{
            time = $timestamp
            sample_started_at = $sampleStarted
            host_load = $hostSample
            host_memory = $memory
            account = $containerValues[$AccountContainer]
            oceanbase = $containerValues["onecard-dev-onecard-oceanbase-1"]
            rocketmq = $containerValues["onecard-dev-onecard-rocketmq-broker-1"]
            hikari_metrics = $hikari
            gc_metrics = $gc
        } | Export-Csv -LiteralPath $resourceLog -NoTypeInformation -Append
        if (($lines | Where-Object { $_ -like "state=*" }) -and $exitCode -eq 0) {
            $lastDatabaseStats = Get-RemoteAccountStats
        }
        Write-Output "[$timestamp] account=$($containerValues[$AccountContainer]) OceanBase=$($containerValues['onecard-dev-onecard-oceanbase-1']) k6=$([string]$state -replace '^state=', '')"
    }

    foreach ($file in @(
        @{ Remote = $remoteSummary; Local = (Join-Path $outputDirectory "k6-summary.json") },
        @{ Remote = $remoteStdout; Local = (Join-Path $outputDirectory "k6-stdout.log") },
        @{ Remote = $remoteStderr; Local = (Join-Path $outputDirectory "k6-stderr.log") }
    )) {
        scp ("${SshTarget}:$($file.Remote)") $file.Local | Out-Null
        if ($LASTEXITCODE -ne 0) {
            throw "Unable to retrieve Phase 2 k6 evidence from the server."
        }
    }
    Remove-Phase2K6SummarySecrets -Path (Join-Path $outputDirectory "k6-summary.json")
    if (-not $lastDatabaseStats) {
        $lastDatabaseStats = Get-RemoteAccountStats
    }
    $lastDatabaseStats | Set-Content -LiteralPath (Join-Path $outputDirectory "database-after.txt")

    $tokenValues = @($debitToken, $creditToken, $refundToken)
    foreach ($path in @("k6-stdout.log", "k6-stderr.log")) {
        $logPath = Join-Path $outputDirectory $path
        $content = [IO.File]::ReadAllText($logPath)
        $hadCredential = $false
        foreach ($token in $tokenValues) {
            if ($token -and $content.Contains([string]$token)) {
                $content = $content.Replace($token, "[REDACTED]")
                $hadCredential = $true
            }
        }
        foreach ($secret in $clientSecrets.Values) {
            if ($secret -and $content.Contains([string]$secret)) {
                $content = $content.Replace([string]$secret, "[REDACTED]")
                $hadCredential = $true
            }
        }
        if ($content -match '(?i)\bBearer\s+[A-Za-z0-9._~+/-]+=*') {
            $content = [regex]::Replace($content, '(?i)(\bBearer\s+)[A-Za-z0-9._~+/-]+=*', '$1[REDACTED]')
            $hadCredential = $true
        }
        $content | Set-Content -LiteralPath $logPath -NoNewline
        if ($hadCredential) {
            throw "A temporary bearer token appeared in k6 output; local evidence was redacted."
        }
    }

    $summary = Get-Content -LiteralPath (Join-Path $outputDirectory "k6-summary.json") -Raw | ConvertFrom-Json
    $businessIterations = $summary.metrics.iterations
    $httpRequests = $summary.metrics.http_reqs
    $failedRate = [double]$summary.metrics.http_req_failed.value
    $checkPasses = [long]$summary.metrics.checks.passes
    $checkFailures = [long]$summary.metrics.checks.fails
    $droppedIterations = [long]$summary.metrics.dropped_iterations.count
    $lastProgress = Select-String -LiteralPath (Join-Path $outputDirectory "k6-stdout.log") `
        -Pattern '(\d+) interrupted iterations' | Select-Object -Last 1
    $interruptedIterations = if ($lastProgress) { $lastProgress.Matches[0].Groups[1].Value } else { 'unknown' }
    $durationSeconds = [int]($Duration.Substring(0, $Duration.Length - 1)) *
        @{ s = 1; m = 60; h = 3600 }[$Duration.Substring($Duration.Length - 1)]
    $expectedRequests = [math]::Ceiling($RatePerMinute * $durationSeconds / 60)
    $accepted = Test-Phase2PerformanceAcceptance -Summary $summary -ExpectedRequests $expectedRequests `
        -ExitCode $exitCode -InterruptedIterations $interruptedIterations `
        -OutboxSamples $outboxSamples.ToArray() -DatabaseStats $lastDatabaseStats
    $oldestPending = ($outboxSamples | Measure-Object -Property oldest_seconds -Maximum).Maximum
    $report = @(
        "# Stage 2 Account Business Performance",
        "",
        "- Development load, latency, delivery and ledger thresholds: $(if ($accepted) { 'PASS' } else { 'FAIL' }).",
        "- Workload: $RatePerMinute requests/minute across four sites; target debit/credit/refund pattern is 92/7/1 per 100 iterations. Short or interrupted runs may differ.",
        "- k6 VUs: preallocated $PreallocatedVus; maximum $MaxVus.",
        "- Scheduled: $($RatePerMinute) business requests/minute for $Duration; completed: $($businessIterations.count).",
        "- Business throughput: $([math]::Round([double]$businessIterations.rate * 60, 1)) requests/minute; total HTTP requests including token renewals: $($httpRequests.count).",
        "- Latency: p50=$([math]::Round([double]$summary.metrics.http_req_duration.med, 1)) ms, p95=$([math]::Round([double]$summary.metrics.http_req_duration.'p(95)', 1)) ms, p99=$([math]::Round([double]$summary.metrics.http_req_duration.'p(99)', 1)) ms.",
        "- HTTP failure rate: $([math]::Round($failedRate * 100, 4))%; checks: $checkPasses passed, $checkFailures failed; dropped iterations: $droppedIterations.",
        "- Interrupted iterations: $interruptedIterations; interrupted requests may still commit on the server.",
        "- Outbox: oldest pending maximum $oldestPending seconds (limit 10); samples in outbox-samples.csv.",
        "- Environment: remote Docker on 192.168.0.41; account container $AccountContainer, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.",
        "- Container-local management port: $ManagementPort; missing resource samples do not imply zero wait or errors.",
        "- Dataset: $datasetAccountCount synthetic accounts/cards and $datasetRefundCount refund originals supplied by the selected fixture file.",
        "- Distribution: uniform by site and across the accounts supplied for each site; no read workload.",
        "- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.",
        "- Approved development limits: HTTP failure <1%, zero dropped/interrupted iterations, p95 <=1000 ms, oldest pending <=10 s, zero ledger differences. Formal acceptance also requires 30 minutes at 3200/min and separate recovery evidence. Production capacity and future business consumers belong to later stages.",
        "- Run ID: $runId"
    )
    $report | Set-Content -LiteralPath (Join-Path $outputDirectory "report.md")
    Write-Output "Performance report: $(Join-Path $outputDirectory 'report.md')"
    if (-not $accepted) {
        throw "The Stage 2 run did not meet the approved load, latency, delivery or ledger thresholds."
    }
} finally {
    if ($tunnel -and -not $tunnel.HasExited) {
        Stop-Process -Id $tunnel.Id -Force -ErrorAction SilentlyContinue
    }
    $debitToken = $null
    $creditToken = $null
    $refundToken = $null
    Remove-Item -LiteralPath $localCredentials -Force -ErrorAction SilentlyContinue
    if ($remoteRunStarted) {
        ssh -o BatchMode=yes $SshTarget `
            "rm -f '$remoteRun/k6.env' '$remoteRun/k6-summary.json'; if [ ! -f '$remoteRun/k6.exit' ] && [ -f '$remoteRun/k6.pid' ]; then kill -- -`$(cat '$remoteRun/k6.pid') 2>/dev/null || true; fi; rm -f '$remoteCredentials'" |
            Out-Null
    } else {
        ssh -o BatchMode=yes $SshTarget "rm -f '$remoteRun/k6.env' '$remoteCredentials'" 2>$null | Out-Null
    }
}
