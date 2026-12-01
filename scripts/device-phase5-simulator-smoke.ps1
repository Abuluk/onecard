[CmdletBinding()]
param(
    [ValidateRange(1, 5)]
    [int]$RepeatCount = 2
)

$ErrorActionPreference = "Stop"

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$runId = [guid]::NewGuid().ToString("N").Substring(0, 12)
$outputDirectory = Join-Path $repoRoot "artifacts/device-phase5-simulator-$runId"
$reportPath = Join-Path $outputDirectory "report.json"
$maven = Join-Path $repoRoot "mvnw.cmd"
$testReport = Join-Path $repoRoot "services/onecard-device-service/target/surefire-reports/TEST-com.onecard.device.DeviceProtocolTlsHandshakeTest.xml"
$previousGateValue = [Environment]::GetEnvironmentVariable("DEVICE_SIMULATOR_E2E_ENABLED", "Process")
$runs = [System.Collections.Generic.List[object]]::new()
$result = "FAIL"
$failure = $null
$exitCode = 0

function Read-SimulatorTestResult([int]$Round, [int]$MavenExitCode, [DateTimeOffset]$StartedAt,
        [DateTimeOffset]$FinishedAt) {
    if (-not (Test-Path -LiteralPath $testReport)) {
        return [ordered]@{
            round = $Round
            mavenExitCode = $MavenExitCode
            startedAt = $StartedAt.ToString("o")
            finishedAt = $FinishedAt.ToString("o")
            tests = 0
            failures = 0
            errors = 0
            skipped = 0
            failedTestNames = @()
            reportFound = $false
            reportFresh = $false
        }
    }

    $reportFile = Get-Item -LiteralPath $testReport
    [xml]$suiteDocument = [IO.File]::ReadAllText($testReport)
    $suite = $suiteDocument.testsuite
    $failedTestNames = @($suite.SelectNodes("testcase[failure or error]") | ForEach-Object { $_.name })
    return [ordered]@{
        round = $Round
        mavenExitCode = $MavenExitCode
        startedAt = $StartedAt.ToString("o")
        finishedAt = $FinishedAt.ToString("o")
        tests = [int]$suite.tests
        failures = [int]$suite.failures
        errors = [int]$suite.errors
        skipped = [int]$suite.skipped
        failedTestNames = $failedTestNames
        reportFound = $true
        reportFresh = $reportFile.LastWriteTimeUtc -ge $StartedAt.UtcDateTime
    }
}

try {
    New-Item -ItemType Directory -Path $outputDirectory -Force | Out-Null
    [Environment]::SetEnvironmentVariable("DEVICE_SIMULATOR_E2E_ENABLED", "true", "Process")
    $mavenArguments = @(
        "--batch-mode",
        "--no-transfer-progress",
        "-pl", "services/onecard-device-service",
        "-am",
        "-Dtest=DeviceProtocolTlsHandshakeTest",
        "-Dsurefire.failIfNoSpecifiedTests=false",
        "test"
    )

    for ($round = 1; $round -le $RepeatCount; $round++) {
        $startedAt = [DateTimeOffset]::Now
        $null = & $maven @mavenArguments 2>&1
        $mavenExitCode = $LASTEXITCODE
        $finishedAt = [DateTimeOffset]::Now
        $roundResult = Read-SimulatorTestResult $round $mavenExitCode $startedAt $finishedAt
        $runs.Add($roundResult)
        Write-Output "Simulator round $round of ${RepeatCount}: $($roundResult.tests) tests, $($roundResult.failures) failures, $($roundResult.skipped) skipped."

        if ($mavenExitCode -ne 0 -or -not $roundResult.reportFound -or -not $roundResult.reportFresh -or
                $roundResult.tests -lt 2 -or
                $roundResult.failures -ne 0 -or $roundResult.errors -ne 0 -or $roundResult.skipped -ne 0) {
            throw "Simulator round $round failed. See the Surefire test report for test names and counts."
        }
    }

    $result = "PASS"
} catch {
    $exitCode = 1
    $failure = $_.Exception.Message
} finally {
    [Environment]::SetEnvironmentVariable("DEVICE_SIMULATOR_E2E_ENABLED", $previousGateValue, "Process")
    $commit = (& git -C $repoRoot rev-parse --short HEAD).Trim()
    $report = [ordered]@{
        result = $result
        commit = $commit
        repeatCount = $RepeatCount
        generatedAt = [DateTimeOffset]::Now.ToString("o")
        testScope = "Embedded HTTPS listener, generated test-only mTLS certificates, and isolated H2 data."
        dataHandling = "The report contains test counts and failing test names only. Request bodies and private keys are not recorded."
        cleanup = "Each run deletes its UUID-scoped tenant rows in finally and removes generated TLS files after the test class."
        runs = @($runs.ToArray())
        failure = $failure
    }
    if (Test-Path -LiteralPath $outputDirectory) {
        [IO.File]::WriteAllText($reportPath, ($report | ConvertTo-Json -Depth 6), [Text.UTF8Encoding]::new($false))
    }
}

if ($exitCode -eq 0) {
    Write-Output "Device simulator smoke passed. Redacted report: $reportPath"
} else {
    Write-Output "Device simulator smoke failed. Redacted report: $reportPath"
}
exit $exitCode
