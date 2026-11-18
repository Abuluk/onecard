function Remove-Phase2K6SummarySecrets {
    param(
        [Parameter(Mandatory = $true)]
        [string] $Path
    )

    $summary = Get-Content -LiteralPath $Path -Raw | ConvertFrom-Json
    $setupData = $summary.PSObject.Properties['setup_data']
    if ($setupData -and $setupData.Value) {
        foreach ($propertyName in @('credentials', 'tokenCache')) {
            if ($setupData.Value.PSObject.Properties[$propertyName]) {
                $setupData.Value.PSObject.Properties.Remove($propertyName)
            }
        }
    }

    [IO.File]::WriteAllText(
        $Path,
        ($summary | ConvertTo-Json -Depth 100),
        [Text.UTF8Encoding]::new($false)
    )
}

function Test-Phase2PerformanceAcceptance {
    param($Summary, [long] $ExpectedRequests, [int] $ExitCode,
        [string] $InterruptedIterations, [object[]] $OutboxSamples, [string] $DatabaseStats)

    $metrics = $Summary.metrics
    foreach ($value in @($metrics.iterations.count, $metrics.http_req_failed.value,
        $metrics.checks.passes, $metrics.checks.fails, $metrics.dropped_iterations.count)) {
        if ($null -eq $value) { return $false }
    }
    $p95 = $metrics.http_req_duration.'p(95)'
    if ($ExitCode -ne 0 -or $InterruptedIterations -ne '0' -or
        $metrics.iterations.count -lt $ExpectedRequests -or
        $metrics.iterations.count -gt ($ExpectedRequests + 1) -or
        $null -eq $p95 -or [double]::IsNaN($p95) -or $p95 -gt 1000 -or
        $metrics.http_req_failed.value -ge 0.01 -or $metrics.dropped_iterations.count -ne 0 -or
        $metrics.checks.passes -le 0 -or
        ($metrics.checks.fails / [double]($metrics.checks.passes + $metrics.checks.fails)) -ge 0.01 -or
        @($OutboxSamples).Count -eq 0) {
        return $false
    }
    foreach ($sample in $OutboxSamples) {
        if ($null -eq $sample.oldest_seconds -or $sample.oldest_seconds -gt 10) {
            return $false
        }
    }
    $first = @($OutboxSamples | Select-Object -First 6)
    $last = @($OutboxSamples | Select-Object -Last 6)
    if ($first.Count -eq 6 -and $last.Count -eq 6) {
        $firstAverage = ($first | Measure-Object -Property pending -Average).Average
        $lastAverage = ($last | Measure-Object -Property pending -Average).Average
        if ($lastAverage -gt 1000 -and $lastAverage -gt ($firstAverage + 1000)) {
            return $false
        }
    }
    foreach ($invariant in @('balance_mismatches', 'unbalanced_journals', 'outbox_manual_review')) {
        if ($DatabaseStats -notmatch "(?m)^$invariant\s+0\s*$") {
            return $false
        }
    }
    return $true
}
