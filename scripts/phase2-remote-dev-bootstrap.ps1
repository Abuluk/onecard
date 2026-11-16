param(
    [string] $DockerHost = "ssh://admin1@192.168.0.41",
    [string] $SshTarget = "admin1@192.168.0.41"
)

$ErrorActionPreference = "Stop"
$contextName = "onecard-phase2-context-$([guid]::NewGuid().ToString('N').Substring(0, 10))"
$workRoot = Join-Path $env:TEMP "onecard-phase2-$([guid]::NewGuid().ToString('N'))"
$realmPath = Join-Path $workRoot "onecard-dev-realm.json"
$credentialPath = Join-Path $workRoot "client-secrets.json"
$remoteBase = "/home/admin1/onecard-dev/phase2"
$dockerContextCreated = $false
$savedDockerContext = $env:DOCKER_CONTEXT
$keycloakImage = "quay.io/keycloak/keycloak:26.8.1@sha256:3f3c5f8e03c614774b4bd9173b88391fefa4153bfc010d8012d59ad825377332"

function New-TestSecret {
    $bytes = [Security.Cryptography.RandomNumberGenerator]::GetBytes(32)
    return [Convert]::ToBase64String($bytes).TrimEnd("=").Replace("+", "-").Replace("/", "_")
}

function Assert-LastCommand([string] $Message) {
    if ($LASTEXITCODE -ne 0) {
        throw $Message
    }
}

if ([string]::IsNullOrWhiteSpace($DockerHost) -or [string]::IsNullOrWhiteSpace($SshTarget)) {
    throw "DockerHost and SshTarget are required."
}

try {
    New-Item -ItemType Directory -Path $workRoot | Out-Null

    $existing = ssh -o BatchMode=yes $SshTarget "docker ps -a --format '{{.Names}}' | grep -E '^(onecard-dev-keycloak-phase2|onecard-dev-account-phase2)$' || true"
    Assert-LastCommand "Unable to check for existing Phase 2 containers."
    $existingNames = @($existing | ForEach-Object { $_.Trim() } | Where-Object { $_ })
    if ($existingNames -contains "onecard-dev-account-phase2") {
        throw "The Phase 2 account container already exists. The bootstrap will not replace it."
    }
    $reuseKeycloak = $existingNames -contains "onecard-dev-keycloak-phase2"

    $portsInUse = ssh -o BatchMode=yes $SshTarget "ss -Hln '( sport = :18080 or sport = :18082 )'"
    Assert-LastCommand "Unable to check the development-only loopback ports."
    if ((-not $reuseKeycloak) -and -not [string]::IsNullOrWhiteSpace(($portsInUse | Out-String).Trim())) {
        throw "A Phase 2 loopback port is already in use on the server."
    }

    $dbAppPassword = New-TestSecret
    $dbMigrationPassword = New-TestSecret
    if ($reuseKeycloak) {
        $clientSecrets = ssh -o BatchMode=yes $SshTarget "cat $remoteBase/credentials/client-secrets.json" |
            ConvertFrom-Json -AsHashtable
        Assert-LastCommand "Unable to read the existing private Phase 2 client credentials."
        if (-not $clientSecrets["onecard-transaction-to-account"] -or
            -not $clientSecrets["onecard-payment-adapter-to-account"] -or
            -not $clientSecrets["onecard-phase2-card-fixture"]) {
            throw "The existing Keycloak instance has no complete Phase 2 client credential file."
        }
    } else {
        $clientSecrets = @{
            "onecard-transaction-to-account" = New-TestSecret
            "onecard-payment-adapter-to-account" = New-TestSecret
            "onecard-phase2-card-fixture" = New-TestSecret
        }

        $realm = Get-Content (Join-Path $PSScriptRoot "../tests/keycloak/onecard-dev-realm.json") -Raw |
            ConvertFrom-Json
        foreach ($client in @($realm.clients | Where-Object {
            $_.clientId -in @("onecard-transaction-to-account", "onecard-payment-adapter-to-account")
        })) {
            Add-Member -InputObject $client -MemberType NoteProperty -Name secret `
                -Value $clientSecrets[$client.clientId] -Force
        }
        $realm.clients = @($realm.clients) + @([pscustomobject]@{
            clientId = "onecard-phase2-card-fixture"
            enabled = $true
            clientAuthenticatorType = "client-secret"
            secret = $clientSecrets["onecard-phase2-card-fixture"]
            serviceAccountsEnabled = $true
            standardFlowEnabled = $false
            directAccessGrantsEnabled = $false
            protocol = "openid-connect"
            optionalClientScopes = @("onecard.account.card.manage")
            protocolMappers = @([pscustomobject]@{
                name = "onecard-account-service-audience"
                protocol = "openid-connect"
                protocolMapper = "oidc-audience-mapper"
                consentRequired = $false
                config = @{
                    "included.client.audience" = "onecard-account-service"
                    "id.token.claim" = "false"
                    "access.token.claim" = "true"
                    "userinfo.token.claim" = "false"
                    "introspection.token.claim" = "true"
                }
            })
        })
        [IO.File]::WriteAllText($realmPath, ($realm | ConvertTo-Json -Depth 40), [Text.UTF8Encoding]::new($false))
        [IO.File]::WriteAllText($credentialPath, ($clientSecrets | ConvertTo-Json -Depth 5),
            [Text.UTF8Encoding]::new($false))

        ssh -o BatchMode=yes $SshTarget "mkdir -p $remoteBase/auth-import $remoteBase/credentials && chmod 700 $remoteBase $remoteBase/auth-import $remoteBase/credentials"
        Assert-LastCommand "Unable to prepare the remote Phase 2 directory."
        scp $realmPath ("${SshTarget}:$remoteBase/auth-import/onecard-dev-realm.json") | Out-Null
        Assert-LastCommand "Unable to transfer the temporary Keycloak realm."
        scp $credentialPath ("${SshTarget}:$remoteBase/credentials/client-secrets.json") | Out-Null
        Assert-LastCommand "Unable to transfer the temporary Keycloak client credentials."
        ssh -o BatchMode=yes $SshTarget "chmod 600 $remoteBase/auth-import/onecard-dev-realm.json $remoteBase/credentials/client-secrets.json"
        Assert-LastCommand "Unable to restrict remote credential file permissions."
    }

    $databaseSql = @"
CREATE DATABASE IF NOT EXISTS onecard_account_perf;
CREATE USER IF NOT EXISTS 'onecard_perf_app'@'%' IDENTIFIED BY '$dbAppPassword';
ALTER USER 'onecard_perf_app'@'%' IDENTIFIED BY '$dbAppPassword';
CREATE USER IF NOT EXISTS 'onecard_perf_migrator'@'%' IDENTIFIED BY '$dbMigrationPassword';
ALTER USER 'onecard_perf_migrator'@'%' IDENTIFIED BY '$dbMigrationPassword';
GRANT SELECT, INSERT, UPDATE, DELETE ON onecard_account_perf.* TO 'onecard_perf_app'@'%';
GRANT ALL PRIVILEGES ON onecard_account_perf.* TO 'onecard_perf_migrator'@'%';
"@
    $databaseSql | ssh -o BatchMode=yes $SshTarget "docker exec -i onecard-dev-onecard-oceanbase-1 obclient -h 127.0.0.1 -u root@onecard -P 2881"
    Assert-LastCommand "Unable to prepare the dedicated OceanBase performance schema."

    docker context create $contextName --docker "host=$DockerHost" | Out-Null
    Assert-LastCommand "Unable to create the remote Docker context."
    $dockerContextCreated = $true
    $env:DOCKER_CONTEXT = $contextName

    docker image tag "docker.1panel.live/library/eclipse-temurin:25-jre-alpine" "eclipse-temurin:25-jre-alpine"
    Assert-LastCommand "Unable to map the cached Java 25 runtime image."
    docker build --file (Join-Path $PSScriptRoot "../services/onecard-account-service/Dockerfile") `
        --tag onecard-dev/account-service:phase2 `
        (Join-Path $PSScriptRoot "../services/onecard-account-service")
    Assert-LastCommand "Unable to build the account-service image on the remote Docker engine."

    if (-not $reuseKeycloak) {
        $keycloakArgs = @(
            "--context", $contextName, "run", "--detach", "--name", "onecard-dev-keycloak-phase2",
            "--network", "onecard-dev_onecard-private", "--network-alias", "keycloak",
            "--publish", "127.0.0.1:18080:8080", "--memory", "1g", "--cpus", "1.5",
            "--restart", "unless-stopped", "--env", "KC_HTTP_ENABLED=true",
            "--env", "KC_HOSTNAME=http://keycloak:8080", "--env", "KC_HOSTNAME_STRICT=false",
            "--env", "KC_HEALTH_ENABLED=true", "--env", "JAVA_OPTS_APPEND=-Xms256m -Xmx640m",
            "--volume", "onecard-dev_keycloak-phase2-data:/opt/keycloak/data",
            "--volume", "$remoteBase/auth-import:/opt/keycloak/data/import:ro",
            $keycloakImage, "start-dev", "--import-realm"
        )
        $null = & docker @keycloakArgs 2>&1
        Assert-LastCommand "Unable to start the Phase 2 Keycloak container."
    }

    $keycloakIp = docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' `
        onecard-dev-keycloak-phase2
    Assert-LastCommand "Unable to resolve the Keycloak private-network address."
    $realmReady = $false
    for ($attempt = 0; $attempt -lt 120; $attempt++) {
        $probe = ssh -o BatchMode=yes $SshTarget `
            "curl --silent --output /dev/null --write-out '%{http_code}' http://${keycloakIp}:8080/realms/onecard-dev/.well-known/openid-configuration" 2>$null
        if ($LASTEXITCODE -eq 0 -and $probe.Trim() -eq "200") {
            $realmReady = $true
            break
        }
        Start-Sleep -Seconds 2
    }
    if (-not $realmReady) {
        throw "Keycloak realm did not become ready; the container and volume are retained for inspection."
    }
    ssh -o BatchMode=yes $SshTarget "rm -f $remoteBase/auth-import/onecard-dev-realm.json; chmod 600 $remoteBase/credentials/client-secrets.json"
    Assert-LastCommand "Unable to remove the one-time realm import file."

    $accountArgs = @(
        "--context", $contextName, "run", "--detach", "--name", "onecard-dev-account-phase2",
        "--network", "onecard-dev_onecard-private", "--publish", "127.0.0.1:18082:8082",
        "--memory", "2g", "--cpus", "2", "--restart", "unless-stopped",
        "--env", "SPRING_PROFILES_ACTIVE=dev", "--env", "SPRING_CLOUD_NACOS_CONFIG_ENABLED=false",
        "--env", "SPRING_CLOUD_NACOS_DISCOVERY_ENABLED=false", "--env", "SERVER_PORT=8082",
        "--env", "ACCOUNT_DB_ENABLED=true",
        "--env", "ACCOUNT_DB_URL=jdbc:mysql://onecard-oceanbase:2881/onecard_account_perf",
        "--env", "ACCOUNT_DB_USERNAME=onecard_perf_app@onecard", "--env", "ACCOUNT_DB_PASSWORD=$dbAppPassword",
        "--env", "ACCOUNT_DB_MIGRATION_URL=jdbc:mysql://onecard-oceanbase:2881/onecard_account_perf",
        "--env", "ACCOUNT_DB_MIGRATION_USERNAME=onecard_perf_migrator@onecard",
        "--env", "ACCOUNT_DB_MIGRATION_PASSWORD=$dbMigrationPassword",
        "--env", "ACCOUNT_DB_SCHEMA=onecard_account_perf", "--env", "ACCOUNT_OUTBOX_ENABLED=true",
        "--env", "ACCOUNT_ROCKETMQ_NAMESRV_ADDR=onecard-rocketmq-namesrv:9876",
        "--env", "OIDC_ISSUER_URI=http://keycloak:8080/realms/onecard-dev",
        "--env", "OIDC_JWK_SET_URI=http://keycloak:8080/realms/onecard-dev/protocol/openid-connect/certs",
        "--env", "OIDC_AUDIENCE=onecard-account-service",
        "--env", "ACCOUNT_CARD_MANAGE_CLIENTS=onecard-phase2-card-fixture",
        "--env", "ACCOUNT_FUNDS_CREDIT_CLIENTS=onecard-payment-adapter-to-account,onecard-clearing-to-account",
        "--env", "ACCOUNT_FUNDS_DEBIT_CLIENTS=onecard-transaction-to-account",
        "--env", "ACCOUNT_FUNDS_REVERSE_CLIENTS=onecard-transaction-to-account,onecard-payment-adapter-to-account,onecard-clearing-to-account",
        "--env", "ACCOUNT_RESERVE_MANAGE_CLIENTS=onecard-transaction-to-account,onecard-device-to-account",
        "onecard-dev/account-service:phase2"
    )
    $null = & docker @accountArgs 2>&1
    Assert-LastCommand "Unable to start the Phase 2 account-service container."

    $accountReady = $false
    for ($attempt = 0; $attempt -lt 120; $attempt++) {
        $health = docker exec onecard-dev-account-phase2 wget -q -O - http://127.0.0.1:8082/actuator/health 2>$null
        if ($LASTEXITCODE -eq 0 -and $health -match '"status":"UP"') {
            $accountReady = $true
            break
        }
        Start-Sleep -Seconds 2
    }
    if (-not $accountReady) {
        throw "Account service did not become healthy; the containers and data are retained for inspection."
    }

    $accountIp = docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' `
        onecard-dev-account-phase2
    Assert-LastCommand "Unable to resolve the account-service private-network address."
    Write-Output "Phase 2 remote runtime is healthy: Keycloak 26.8.1, account service on Java 25, isolated OceanBase schema, and RocketMQ outbox enabled."
    Write-Output "Private-network endpoints: http://${keycloakIp}:8080 (Keycloak), http://${accountIp}:8082 (account service)."
    Write-Output "Client credentials are stored on the server at $remoteBase/credentials/client-secrets.json with mode 600."
} finally {
    $env:DOCKER_CONTEXT = $savedDockerContext
    if ($dockerContextCreated) {
        docker context rm --force $contextName 2>$null | Out-Null
    }
    Remove-Item -LiteralPath $workRoot -Recurse -Force -ErrorAction SilentlyContinue
}
