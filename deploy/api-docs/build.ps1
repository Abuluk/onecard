$ErrorActionPreference = "Stop"

$repositoryRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$siteRoot = Join-Path $PSScriptRoot "site"
$openApiOutput = Join-Path $siteRoot "openapi"
$redoclyCli = Join-Path $repositoryRoot "tools\apigen\node_modules\@redocly\cli\bin\cli.js"
$openApiSource = Join-Path $repositoryRoot "docs\api\openapi"

if (-not (Test-Path -LiteralPath $redoclyCli)) {
    throw "OpenAPI tooling is missing. Run npm ci --prefix tools/apigen first."
}

New-Item -ItemType Directory -Path $siteRoot, $openApiOutput -Force | Out-Null
Copy-Item -LiteralPath (Join-Path $PSScriptRoot "index.html") -Destination (Join-Path $siteRoot "index.html") -Force

$specifications = @(
    @{ Name = "account"; Title = "OneCard Account Service"; File = "account-service.yaml" },
    @{ Name = "transaction"; Title = "OneCard Transaction Service"; File = "transaction-service.yaml" },
    @{ Name = "payment-adapter"; Title = "OneCard Payment Adapter Service"; File = "payment-adapter-service.yaml" },
    @{ Name = "risk"; Title = "OneCard Risk Service"; File = "risk-service.yaml" }
)

foreach ($specification in $specifications) {
    $source = Join-Path $openApiSource $specification.File
    Copy-Item -LiteralPath $source -Destination (Join-Path $openApiOutput $specification.File) -Force
    $output = Join-Path $siteRoot ($specification.Name + ".html")
    & node $redoclyCli build-docs $source --inlineBundle --title $specification.Title --output $output
    if ($LASTEXITCODE -ne 0) {
        throw "Failed to generate API documentation for $($specification.File)."
    }
}

Write-Host "Generated offline API documentation in $siteRoot"
