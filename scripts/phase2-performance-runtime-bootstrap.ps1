param(
    [string] $DockerHost = "ssh://admin1@192.168.0.41",
    [string] $SshTarget = "admin1@192.168.0.41"
)

$ErrorActionPreference = "Stop"
$remoteBase = "/home/admin1/onecard-dev/phase2"
$importDirectory = "$remoteBase/perf-auth-import"
$temporaryDirectory = Join-Path $env:TEMP "onecard-phase2-perf-auth-$([guid]::NewGuid().ToString('N'))"
$realmPath = Join-Path $temporaryDirectory "onecard-dev-realm.json"
$contextName = "onecard-phase2-runtime-context-$([guid]::NewGuid().ToString('N').Substring(0, 10))"
$contextCreated = $false
$savedDockerContext = $env:DOCKER_CONTEXT

function Invoke-Remote([string] $Command) {
    $result = ssh -o BatchMode=yes $SshTarget $Command 2>&1 | Out-String
    if ($LASTEXITCODE -ne 0) {
        throw "Remote Phase 2 performance runtime operation failed: $($result.Trim())"
    }
    return $result.Trim()
}

try {
    $existing = Invoke-Remote "docker ps -a --format '{{.Names}}' | grep -E '^(onecard-dev-keycloak-perf-phase2|onecard-dev-account-perf-phase2)$' || true"
    $existingNames = @($existing -split "`r?`n" | ForEach-Object { $_.Trim() } | Where-Object { $_ })
    if ($existingNames -contains "onecard-dev-account-perf-phase2") {
        throw "The Phase 2 performance account container already exists; the bootstrap will not replace it."
    }
    $reuseKeycloak = $existingNames -contains "onecard-dev-keycloak-perf-phase2"

    if (-not $reuseKeycloak) {
        New-Item -ItemType Directory -Path $temporaryDirectory | Out-Null
        $secrets = Invoke-Remote "cat $remoteBase/credentials/client-secrets.json" | ConvertFrom-Json -AsHashtable
        $realm = Get-Content (Join-Path $PSScriptRoot "../tests/keycloak/onecard-dev-realm.json") -Raw |
            ConvertFrom-Json
        $realm | Add-Member -MemberType NoteProperty -Name accessTokenLifespan -Value 3600 -Force
        foreach ($client in @($realm.clients | Where-Object {
            $_.clientId -in @("onecard-transaction-to-account", "onecard-payment-adapter-to-account")
        })) {
            $client | Add-Member -MemberType NoteProperty -Name secret `
                -Value $secrets[$client.clientId] -Force
        }
        $realm.clients = @($realm.clients) + @([pscustomobject]@{
            clientId = "onecard-phase2-card-fixture"
            enabled = $true
            clientAuthenticatorType = "client-secret"
            secret = $secrets["onecard-phase2-card-fixture"]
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

        Invoke-Remote "mkdir -p $importDirectory; chmod 700 $remoteBase $importDirectory" | Out-Null
        scp $realmPath ("${SshTarget}:$importDirectory/onecard-dev-realm.json") | Out-Null
        if ($LASTEXITCODE -ne 0) {
            throw "Unable to transfer the one-time performance Keycloak realm import."
        }
        Invoke-Remote "chmod 600 $importDirectory/onecard-dev-realm.json" | Out-Null
    }

    docker context create $contextName --docker "host=$DockerHost" | Out-Null
    if ($LASTEXITCODE -ne 0) {
        throw "Unable to create the remote Docker context."
    }
    $contextCreated = $true
    $env:DOCKER_CONTEXT = $contextName

    if (-not $reuseKeycloak) {
        $image = "quay.io/keycloak/keycloak:26.8.1@sha256:3f3c5f8e03c614774b4bd9173b88391fefa4153bfc010d8012d59ad825377332"
        $keycloakArgs = @(
            "run", "--detach", "--name", "onecard-dev-keycloak-perf-phase2",
            "--network", "onecard-dev_onecard-private", "--network-alias", "keycloak-phase2-perf",
            "--memory", "1g", "--cpus", "1", "--restart", "unless-stopped",
            "--env", "KC_HTTP_ENABLED=true", "--env", "KC_HOSTNAME=http://keycloak-phase2-perf:8080",
            "--env", "KC_HOSTNAME_STRICT=false", "--env", "KC_HEALTH_ENABLED=true",
            "--env", "JAVA_OPTS_APPEND=-Xms256m -Xmx640m",
            "--volume", "onecard-dev_keycloak-phase2-perf-data:/opt/keycloak/data",
            "--volume", "${importDirectory}:/opt/keycloak/data/import:ro",
            $image, "start-dev", "--import-realm"
        )
        $null = & docker @keycloakArgs 2>&1
        if ($LASTEXITCODE -ne 0) {
            throw "Unable to start the dedicated performance Keycloak container."
        }
    }

    $keycloakIp = (Invoke-Remote `
        "docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' onecard-dev-keycloak-perf-phase2").Trim()
    $realmReady = $false
    for ($attempt = 0; $attempt -lt 120; $attempt++) {
        $status = Invoke-Remote `
            "curl --silent --output /dev/null --write-out '%{http_code}' http://${keycloakIp}:8080/realms/onecard-dev/.well-known/openid-configuration || true"
        if ($status -eq "200") {
            $realmReady = $true
            break
        }
        Start-Sleep -Seconds 2
    }
    if (-not $realmReady) {
        throw "The isolated performance Keycloak realm did not become ready; its container and volume are retained."
    }
    if (-not $reuseKeycloak) {
        Invoke-Remote "rm -f $importDirectory/onecard-dev-realm.json" | Out-Null
    }

    $accountCommand = @'
set -eu; if test -f /home/admin1/onecard-dev/phase2/credentials/account-db.json; then app_password=$(python3 -c 'import json; print(json.load(open("/home/admin1/onecard-dev/phase2/credentials/account-db.json"))["appPassword"])'); migrator_password=$(python3 -c 'import json; print(json.load(open("/home/admin1/onecard-dev/phase2/credentials/account-db.json"))["migrationPassword"])'); else app_password=$(docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' onecard-dev-account-phase2 | sed -n 's/^ACCOUNT_DB_PASSWORD=//p'); migrator_password=$(docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' onecard-dev-account-phase2 | sed -n 's/^ACCOUNT_DB_MIGRATION_PASSWORD=//p'); fi; test -n "$app_password"; test -n "$migrator_password"; docker run --detach --name onecard-dev-account-perf-phase2 --network onecard-dev_onecard-private --network-alias account-phase2-perf --memory 2g --cpus 2 --restart unless-stopped --env SPRING_PROFILES_ACTIVE=dev --env SPRING_CLOUD_NACOS_CONFIG_ENABLED=false --env SPRING_CLOUD_NACOS_DISCOVERY_ENABLED=false --env SERVER_PORT=8082 --env MANAGEMENT_SERVER_PORT=9085 --env SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=60 --env SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE=60 --env ACCOUNT_DB_ENABLED=true --env ACCOUNT_DB_URL=jdbc:mysql://onecard-oceanbase:2881/onecard_account_perf --env ACCOUNT_DB_USERNAME=onecard_perf_app@onecard --env "ACCOUNT_DB_PASSWORD=$app_password" --env ACCOUNT_DB_MIGRATION_URL=jdbc:mysql://onecard-oceanbase:2881/onecard_account_perf --env ACCOUNT_DB_MIGRATION_USERNAME=onecard_perf_migrator@onecard --env "ACCOUNT_DB_MIGRATION_PASSWORD=$migrator_password" --env ACCOUNT_DB_SCHEMA=onecard_account_perf --env ACCOUNT_OUTBOX_ENABLED=false --env OIDC_ISSUER_URI=http://keycloak-phase2-perf:8080/realms/onecard-dev --env OIDC_JWK_SET_URI=http://keycloak-phase2-perf:8080/realms/onecard-dev/protocol/openid-connect/certs --env OIDC_AUDIENCE=onecard-account-service --env ACCOUNT_CARD_MANAGE_CLIENTS=onecard-phase2-card-fixture --env ACCOUNT_FUNDS_CREDIT_CLIENTS=onecard-payment-adapter-to-account,onecard-clearing-to-account --env ACCOUNT_FUNDS_DEBIT_CLIENTS=onecard-transaction-to-account --env ACCOUNT_FUNDS_REVERSE_CLIENTS=onecard-transaction-to-account,onecard-payment-adapter-to-account,onecard-clearing-to-account --env ACCOUNT_RESERVE_MANAGE_CLIENTS=onecard-transaction-to-account,onecard-device-to-account onecard-dev/account-service:phase2
'@
    ssh -o BatchMode=yes $SshTarget $accountCommand
    if ($LASTEXITCODE -ne 0) {
        throw "Unable to start the dedicated performance account-service container."
    }

    $accountReady = $false
    for ($attempt = 0; $attempt -lt 120; $attempt++) {
        $health = Invoke-Remote `
            "docker exec onecard-dev-account-perf-phase2 wget -q -O - http://127.0.0.1:9085/actuator/health 2>/dev/null || true"
        if ($health -match '"status":"UP"') {
            $accountReady = $true
            break
        }
        Start-Sleep -Seconds 2
    }
    if (-not $accountReady) {
        throw "The dedicated performance account service did not become healthy; its container is retained."
    }

    $accountIp = (Invoke-Remote `
        "docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' onecard-dev-account-perf-phase2").Trim()
    Write-Output "Isolated performance runtime is healthy; its scoped issuer uses a one-hour access-token lifespan."
    Write-Output "Private endpoints: Keycloak http://${keycloakIp}:8080; account service http://${accountIp}:8082."
    Write-Output "The existing Phase 2 services and OceanBase/RocketMQ volumes remain unchanged."
} finally {
    $env:DOCKER_CONTEXT = $savedDockerContext
    if ($contextCreated) {
        docker context rm --force $contextName | Out-Null
    }
    Remove-Item -LiteralPath $temporaryDirectory -Recurse -Force -ErrorAction SilentlyContinue
}
