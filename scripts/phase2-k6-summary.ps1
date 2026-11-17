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
