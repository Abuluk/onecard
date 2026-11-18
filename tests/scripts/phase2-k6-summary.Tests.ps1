$summaryTargetScript = Join-Path $PSScriptRoot "../../scripts/phase2-k6-summary.ps1"
. (Resolve-Path -LiteralPath $summaryTargetScript).Path

Describe "Phase 2 k6 summary sanitization" {
    It "removes client credentials and bearer tokens while retaining performance metrics" {
        $summaryPath = Join-Path $TestDrive "k6-summary.json"
        @{
            setup_data = @{
                credentials = @{ clients = @{ debit = @{ clientSecret = "test-client-secret" } } }
                tokenCache = @{ debit = @{ value = "test-bearer-token" } }
                runId = "test-run"
            }
            metrics = @{ iterations = @{ count = 96000 } }
        } | ConvertTo-Json -Depth 10 | Set-Content -LiteralPath $summaryPath

        Remove-Phase2K6SummarySecrets -Path $summaryPath

        $sanitizedText = Get-Content -LiteralPath $summaryPath -Raw
        $summary = $sanitizedText | ConvertFrom-Json
        $setupDataProperties = @($summary.setup_data.PSObject.Properties.Name)
        ($setupDataProperties -contains "credentials") | Should Be $false
        ($setupDataProperties -contains "tokenCache") | Should Be $false
        $summary.setup_data.runId | Should Be "test-run"
        $summary.metrics.iterations.count | Should Be 96000
        ($sanitizedText -match "test-client-secret|test-bearer-token") | Should Be $false
    }
}

Describe "Phase 2 development acceptance" {
    BeforeEach {
        $metrics = @{
            iterations = @{ count = 96000 }
            http_req_failed = @{ value = 0 }
            http_req_duration = @{ 'p(95)' = 1000 }
            checks = @{ passes = 96000; fails = 0 }
            dropped_iterations = @{ count = 0 }
        }
        $arguments = @{
            Summary = @{ metrics = $metrics }
            ExpectedRequests = 96000
            ExitCode = 0
            InterruptedIterations = '0'
            OutboxSamples = @(@{ pending = 150; oldest_seconds = 3.2 }, @{ pending = 0; oldest_seconds = 0 })
            DatabaseStats = "balance_mismatches`t0`nunbalanced_journals`t0`noutbox_manual_review`t0"
        }
    }

    It "accepts the approved boundary and complete evidence" {
        Test-Phase2PerformanceAcceptance @arguments | Should Be $true
    }

    It "rejects a successful HTTP run above the latency limit" {
        $metrics.http_req_duration.'p(95)' = 1000.1
        Test-Phase2PerformanceAcceptance @arguments | Should Be $false
    }

    It "rejects missing metrics, dropped work and interrupted work" {
        $metrics.Remove('http_req_failed')
        Test-Phase2PerformanceAcceptance @arguments | Should Be $false
        $metrics.http_req_failed = @{ value = 0 }
        $metrics.dropped_iterations.count = 1
        Test-Phase2PerformanceAcceptance @arguments | Should Be $false
        $metrics.dropped_iterations.count = 0
        $arguments.InterruptedIterations = '1'
        Test-Phase2PerformanceAcceptance @arguments | Should Be $false
    }

    It "rejects slow delivery and missing delivery evidence" {
        $arguments.OutboxSamples = @(@{ pending = 600; oldest_seconds = 10.1 })
        Test-Phase2PerformanceAcceptance @arguments | Should Be $false
        $arguments.OutboxSamples = @()
        Test-Phase2PerformanceAcceptance @arguments | Should Be $false
    }

    It "rejects a queue that grows materially during the run" {
        $arguments.OutboxSamples = @(1..12 | ForEach-Object {
            [pscustomobject]@{ pending = if ($_ -le 6) { 100 } else { 1500 }; oldest_seconds = 5 }
        })
        Test-Phase2PerformanceAcceptance @arguments | Should Be $false
    }


    It "rejects incomplete load and ledger differences" {
        $metrics.iterations.count = 95999
        Test-Phase2PerformanceAcceptance @arguments | Should Be $false
        $metrics.iterations.count = 96000
        $arguments.DatabaseStats = "balance_mismatches`t1`nunbalanced_journals`t0`noutbox_manual_review`t0"
        Test-Phase2PerformanceAcceptance @arguments | Should Be $false
    }
}
