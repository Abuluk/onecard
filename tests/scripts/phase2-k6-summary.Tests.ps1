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
