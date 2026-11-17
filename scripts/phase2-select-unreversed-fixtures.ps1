param(
    [Parameter(Mandatory = $true)] [string] $AccountsFile,
    [Parameter(Mandatory = $true)] [string[]] $CandidateFiles,
    [ValidateRange(1, 10000)] [int] $RefundsPerSite = 240,
    [string] $SshTarget = "admin1@192.168.0.41"
)

$ErrorActionPreference = "Stop"
$sql = @'
SET SESSION ob_query_timeout = 120000000;
SELECT o.operation_id, o.account_id FROM account_operation o
WHERE o.operation_type = 'DEBIT' AND o.status = 'POSTED' AND o.source_type = 'PERF_FIXTURE' AND o.amount = 0.01
  AND NOT EXISTS (SELECT 1 FROM account_operation r WHERE r.original_operation_id = o.operation_id AND r.status = 'POSTED');
'@
$rows = @($sql | ssh -o BatchMode=yes $SshTarget `
    'docker exec -i onecard-dev-onecard-oceanbase-1 obclient -h 127.0.0.1 -u root@onecard -P 2881 -N onecard_account_perf')
if ($LASTEXITCODE -ne 0) { throw "Could not inspect the posted synthetic debit operations." }
$eligible = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
foreach ($row in $rows) { [void]$eligible.Add($row.Trim()) }

$base = Get-Content -Raw -Encoding UTF8 (Resolve-Path -LiteralPath $AccountsFile) | ConvertFrom-Json
$accounts = @($base.accounts)
$sites = @($accounts.siteId | Sort-Object -Unique)
if ($sites.Count -ne 4 -or @($accounts | Where-Object { -not $_.accountId -or -not $_.cardId -or -not $_.siteId }).Count -gt 0) {
    throw "The account file must contain valid account/card pairs for exactly four sites."
}
$accountSites = @{}
foreach ($account in $accounts) {
    if ($accountSites.ContainsKey($account.accountId)) { throw "Account IDs must be unique in the account file." }
    $accountSites[$account.accountId] = $account.siteId
}
$seen = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
$selected = [Collections.Generic.List[object]]::new()
$counts = @{}
foreach ($site in $sites) { $counts[$site] = 0 }
foreach ($path in $CandidateFiles) {
    $candidate = Get-Content -Raw -Encoding UTF8 (Resolve-Path -LiteralPath $path) | ConvertFrom-Json
    foreach ($entry in $candidate.refundOriginals) {
        if (-not $counts.ContainsKey($entry.siteId) -or $counts[$entry.siteId] -ge $RefundsPerSite) { continue }
        $key = "$($entry.operationId)`t$($entry.accountId)"
        if ($accountSites[$entry.accountId] -eq $entry.siteId -and $eligible.Contains($key) -and $seen.Add($entry.operationId)) {
            $selected.Add($entry)
            $counts[$entry.siteId]++
        }
    }
}
foreach ($site in $sites) {
    if ($counts[$site] -ne $RefundsPerSite) { throw "Site $site has only $($counts[$site]) unused posted originals." }
}
$outputDirectory = Join-Path (Resolve-Path (Join-Path $PSScriptRoot "../artifacts")) `
    "phase2-account-load-$([guid]::NewGuid().ToString('N'))"
New-Item -ItemType Directory -Path $outputDirectory | Out-Null
$dataPath = Join-Path $outputDirectory "account-ledger.json"
$document = @{ accounts = $accounts; refundOriginals = @($selected) } | ConvertTo-Json -Depth 8
[IO.File]::WriteAllText($dataPath, $document, [Text.UTF8Encoding]::new($false))
Write-Output "Performance data: $dataPath"
Write-Output "Verified $RefundsPerSite distinct, posted and unreversed fixture debits per site."
