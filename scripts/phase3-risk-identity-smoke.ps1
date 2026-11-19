param(
    [Parameter(Mandatory = $true)][string]$SshTarget,
    [string]$Network = "onecard-dev_onecard-private"
)

$ErrorActionPreference = 'Stop'
$runId = [Guid]::NewGuid().ToString('N').Substring(0, 12)
$keycloakName = "onecard-phase3-idp-$runId"
$accountName = "onecard-phase3-account-$runId"
$databaseName = "onecard_phase3_identity_$runId"
$remoteDir = "/home/admin1/onecard-phase3-$runId"
$localDir = Join-Path ([IO.Path]::GetTempPath()) "onecard-phase3-$runId"
$realmPath = Join-Path $localDir 'realm.json'
$tunnel = $null
$schemaCreated = $false

function Invoke-Remote([string]$Command) {
    $result = ssh -o BatchMode=yes $SshTarget $Command
    if ($LASTEXITCODE -ne 0) { throw 'Remote phase 3 identity operation failed.' }
    return $result
}

function New-TestSecret {
    return [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(36))
}

try {
    New-Item -ItemType Directory -Path $localDir | Out-Null
    $riskSecret = New-TestSecret
    $fixtureSecret = New-TestSecret
    $realm = Get-Content (Join-Path $PSScriptRoot '../tests/keycloak/onecard-dev-realm.json') -Raw | ConvertFrom-Json
    $riskClient = $realm.clients | Where-Object { $_.clientId -eq 'onecard-risk-to-account' }
    if (@($riskClient).Count -ne 1) { throw 'Risk account client is absent from the realm template.' }
    $riskClient | Add-Member -NotePropertyName secret -NotePropertyValue $riskSecret -Force
    $realm.clients = @($realm.clients) + @([pscustomobject]@{
        clientId = 'onecard-phase3-card-fixture'
        enabled = $true
        clientAuthenticatorType = 'client-secret'
        secret = $fixtureSecret
        serviceAccountsEnabled = $true
        standardFlowEnabled = $false
        directAccessGrantsEnabled = $false
        protocol = 'openid-connect'
        optionalClientScopes = @('onecard.account.card.manage')
        protocolMappers = @([pscustomobject]@{
            name = 'onecard-account-service-audience'
            protocol = 'openid-connect'
            protocolMapper = 'oidc-audience-mapper'
            consentRequired = $false
            config = @{
                'included.client.audience' = 'onecard-account-service'
                'id.token.claim' = 'false'
                'access.token.claim' = 'true'
                'userinfo.token.claim' = 'false'
                'introspection.token.claim' = 'true'
            }
        })
    })
    [IO.File]::WriteAllText($realmPath, ($realm | ConvertTo-Json -Depth 50), [Text.UTF8Encoding]::new($false))
    Invoke-Remote "mkdir -m 700 '$remoteDir'" | Out-Null
    scp -q $realmPath ("${SshTarget}:$remoteDir/realm.json")
    if ($LASTEXITCODE -ne 0) { throw 'Unable to transfer the temporary realm.' }
    Invoke-Remote "chmod 600 '$remoteDir/realm.json'" | Out-Null
    $keycloakImage = Invoke-Remote 'docker inspect -f "{{.Config.Image}}" onecard-dev-keycloak-phase2'
    $accountImage = Invoke-Remote 'docker inspect -f "{{.Config.Image}}" onecard-dev-account-phase2'
    "CREATE DATABASE $databaseName;" | ssh -o BatchMode=yes $SshTarget 'docker exec -i onecard-dev-onecard-oceanbase-1 obclient -h 127.0.0.1 -u root@onecard -P 2881'
    if ($LASTEXITCODE -ne 0) { throw 'Unable to create the isolated account schema.' }
    $schemaCreated = $true
    Invoke-Remote "docker run -d --name '$keycloakName' --network '$Network' --network-alias '$keycloakName' --memory 1g --cpus 1.5 -e KC_HTTP_ENABLED=true -e KC_HOSTNAME=http://${keycloakName}:8080 -e KC_HOSTNAME_STRICT=false -e 'JAVA_OPTS_APPEND=-Xms256m -Xmx640m' -v '$remoteDir/realm.json:/opt/keycloak/data/import/realm.json:ro' '$keycloakImage' start-dev --import-realm" | Out-Null
    Invoke-Remote "docker run -d --name '$accountName' --network '$Network' --memory 1g -e SPRING_PROFILES_ACTIVE=dev -e SPRING_CLOUD_NACOS_CONFIG_ENABLED=false -e SPRING_CLOUD_NACOS_DISCOVERY_ENABLED=false -e ACCOUNT_DB_ENABLED=true -e ACCOUNT_DB_URL=jdbc:mysql://onecard-oceanbase:2881/$databaseName -e ACCOUNT_DB_USERNAME=root@onecard -e ACCOUNT_DB_PASSWORD= -e ACCOUNT_DB_MIGRATION_USERNAME=root@onecard -e ACCOUNT_DB_MIGRATION_PASSWORD= -e ACCOUNT_DB_SCHEMA=$databaseName -e ACCOUNT_CARD_MANAGE_CLIENTS=onecard-phase3-card-fixture -e OIDC_ISSUER_URI=http://${keycloakName}:8080/realms/onecard-dev -e OIDC_JWK_SET_URI=http://${keycloakName}:8080/realms/onecard-dev/protocol/openid-connect/certs '$accountImage'" | Out-Null
    $idpIp = Invoke-Remote "docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' '$keycloakName'"
    $accountIp = Invoke-Remote "docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' '$accountName'"
    $tunnel = Start-Process ssh -WindowStyle Hidden -PassThru -ArgumentList @('-o', 'BatchMode=yes', '-o', 'ExitOnForwardFailure=yes', '-N', '-L', "127.0.0.1:32980:${idpIp}:8080", '-L', "127.0.0.1:32981:${accountIp}:8082", $SshTarget)
    $tokenUrl = 'http://127.0.0.1:32980/realms/onecard-dev/protocol/openid-connect/token'
    $ready = $false
    for ($attempt = 0; $attempt -lt 120; $attempt++) {
        Start-Sleep -Seconds 2
        if ($attempt -gt 0 -and $attempt % 15 -eq 0) { Write-Output 'Waiting for isolated identity and account services.' }
        if ($tunnel.HasExited) { throw 'SSH tunnel terminated before the services became ready.' }
        try {
            $null = Invoke-RestMethod -Uri 'http://127.0.0.1:32981/actuator/health' -TimeoutSec 2
            $null = Invoke-RestMethod -Uri 'http://127.0.0.1:32980/realms/onecard-dev/.well-known/openid-configuration' -TimeoutSec 2
            $ready = $true
            break
        } catch { continue }
    }
    if (-not $ready) {
        Invoke-Remote "docker ps -a --filter name='$keycloakName' --filter name='$accountName' --format '{{.Names}} {{.Status}}'" | Write-Output
        Invoke-Remote "docker logs --tail 20 '$keycloakName' 2>&1" | Write-Output
        Invoke-Remote "docker logs --tail 20 '$accountName' 2>&1" | Write-Output
        throw 'Temporary account service or identity provider did not become ready.'
    }
    $env:ONECARD_RISK_REAL_ACCOUNT_IT_ENABLED = 'true'
    $env:ONECARD_RISK_IT_ACCOUNT_URL = 'http://127.0.0.1:32981'
    $env:ONECARD_RISK_IT_TOKEN_URL = $tokenUrl
    $env:ONECARD_RISK_IT_READ_CLIENT_ID = 'onecard-risk-to-account'
    $env:ONECARD_RISK_IT_READ_CLIENT_SECRET = $riskSecret
    $env:ONECARD_RISK_IT_FIXTURE_CLIENT_ID = 'onecard-phase3-card-fixture'
    $env:ONECARD_RISK_IT_FIXTURE_CLIENT_SECRET = $fixtureSecret
    & (Join-Path $PSScriptRoot '../mvnw.cmd') -q -pl services/onecard-risk-service -am '-Dtest=AccountStatusKeycloakIntegrationTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
    if ($LASTEXITCODE -ne 0) { throw 'Risk identity integration test failed.' }
    Write-Output 'Risk identity smoke passed with an isolated account schema.'
} finally {
    if ($tunnel -and -not $tunnel.HasExited) { Stop-Process -Id $tunnel.Id }
    ssh -o BatchMode=yes $SshTarget "docker rm -f '$accountName' '$keycloakName' >/dev/null 2>&1; rm -f '$remoteDir/realm.json'; rmdir '$remoteDir' 2>/dev/null || true" | Out-Null
    if ($schemaCreated -and $databaseName -match '^onecard_phase3_identity_[a-f0-9]{12}$') {
        "DROP DATABASE $databaseName;" | ssh -o BatchMode=yes $SshTarget 'docker exec -i onecard-dev-onecard-oceanbase-1 obclient -h 127.0.0.1 -u root@onecard -P 2881' | Out-Null
        if ($LASTEXITCODE -ne 0) { Write-Warning "Unable to remove isolated schema $databaseName." }
    }
    if (Test-Path -LiteralPath $realmPath) { Remove-Item -LiteralPath $realmPath -Force }
    if (Test-Path -LiteralPath $localDir) { Remove-Item -LiteralPath $localDir -Force }
    Remove-Item Env:ONECARD_RISK_IT_READ_CLIENT_SECRET, Env:ONECARD_RISK_IT_FIXTURE_CLIENT_SECRET -ErrorAction SilentlyContinue
}
