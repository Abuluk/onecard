param(
    [ValidateSet("up", "status", "down")]
    [string]$Action = "up",
    [switch]$IncludeOceanBase
)

$ErrorActionPreference = "Stop"
$projectRoot = Split-Path -Parent $PSScriptRoot
$environmentFile = Join-Path $projectRoot ".env.docker"
$composeProject = "onecard-local"
$composeFile = "deploy/monitoring/docker-compose.yml"
$statelessComposeFile = "deploy/monitoring/docker-compose.stateless.yml"
$messagingDisabledComposeFile = "deploy/monitoring/docker-compose.messaging-disabled.yml"
$composeFileArguments = @("-f", $composeFile)

if (-not $IncludeOceanBase) {
    $composeFileArguments += @("-f", $statelessComposeFile)
} else {
    $composeFileArguments += @("-f", $messagingDisabledComposeFile)
}

function New-HexSecret {
    return [Convert]::ToHexString(
        [Security.Cryptography.RandomNumberGenerator]::GetBytes(32)
    ).ToLowerInvariant()
}

function Invoke-OneCardCompose {
    docker compose --project-name $composeProject --env-file $environmentFile `
        @composeFileArguments @args
    if ($LASTEXITCODE -ne 0) {
        throw "Docker Compose failed with exit code $LASTEXITCODE."
    }
}

Push-Location $projectRoot
try {
    if (-not (Test-Path -LiteralPath $environmentFile)) {
        $nacosToken = [Convert]::ToBase64String(
            [Security.Cryptography.RandomNumberGenerator]::GetBytes(32)
        )
        $environmentLines = @(
            "NACOS_AUTH_TOKEN=$nacosToken"
            "NACOS_AUTH_IDENTITY_KEY=serverIdentity"
            "NACOS_AUTH_IDENTITY_VALUE=onecard-local"
        )

        foreach ($service in @(
            "ACCOUNT",
            "TRANSACTION",
            "PAYMENT_ADAPTER",
            "CLEARING",
            "NOTIFICATION",
            "RISK",
            "ACCESS",
            "DEVICE"
        )) {
            $environmentLines += "${service}_DB_PASSWORD=$(New-HexSecret)"
            $environmentLines += "${service}_DB_MIGRATION_PASSWORD=$(New-HexSecret)"
        }

        Set-Content -LiteralPath $environmentFile -Value $environmentLines -Encoding ascii
        Write-Host "Created ignored local deployment credentials in .env.docker."
    }

    if ($Action -eq "up") {
        if ($IncludeOceanBase) {
            $dockerMemoryBytes = docker info --format '{{.MemTotal}}'
            if ($LASTEXITCODE -ne 0 -or $dockerMemoryBytes -notmatch '^\d+$') {
                throw "Unable to read the Docker Engine memory allocation."
            }
            if ([long]$dockerMemoryBytes -lt (16 * 1GB)) {
                $availableGiB = [math]::Round(([double]$dockerMemoryBytes / 1GB), 1)
                throw "Docker Engine has $availableGiB GiB available. The OceanBase stack requires at least 16 GiB for the database, application services, and monitoring. Increase the Docker Desktop memory allocation and retry."
            }
        }

        .\mvnw.cmd --batch-mode --no-transfer-progress clean package
        if ($LASTEXITCODE -ne 0) {
            throw "Maven package failed with exit code $LASTEXITCODE."
        }

        if ($IncludeOceanBase) {
            Invoke-OneCardCompose up --build --detach --wait --wait-timeout 1800
        } else {
            $services = @(
                "mysql", "redis", "greptimedb", "n9e", "nacos", "valkey",
                "onecard-rocketmq-namesrv", "onecard-rocketmq-store-init", "onecard-rocketmq-broker",
                "onecard-account-service", "onecard-transaction-service", "onecard-payment-adapter-service",
                "onecard-payment-callback-ingress",
                "onecard-clearing-service", "onecard-notification-service", "onecard-risk-service",
                "onecard-access-service", "onecard-device-service", "onecard-device-protocol-bridge",
                "onecard-gateway", "categraf"
            )
            Invoke-OneCardCompose up --build --detach --wait --wait-timeout 1800 @services
        }
    } elseif ($Action -eq "down") {
        Invoke-OneCardCompose down
    }

    Invoke-OneCardCompose ps
} finally {
    Pop-Location
}
