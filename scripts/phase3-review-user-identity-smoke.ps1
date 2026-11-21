param(
    [Parameter(Mandatory = $true)][string]$SshTarget,
    [string]$Network = 'onecard-dev_onecard-private',
    [switch]$OceanBase
)

$ErrorActionPreference = 'Stop'
$runId = [Guid]::NewGuid().ToString('N').Substring(0, 12)
$name = "onecard-phase3-review-idp-$runId"
$remoteDir = "/home/admin1/onecard-review-idp-$runId"
$localDir = Join-Path ([IO.Path]::GetTempPath()) "onecard-review-idp-$runId"
$realmPath = Join-Path $localDir 'realm.json'
$tunnel = $null
$database = "onecard_risk_user_$runId"
$databaseUser = "p3_risk_user_$runId"
$schemaCreated = $false
$envNames = @('ONECARD_REVIEW_KEYCLOAK_IT_ENABLED', 'ONECARD_REVIEW_IDP_ISSUER', 'ONECARD_REVIEW_IDP_JWKS',
    'ONECARD_REVIEW_IDP_TOKEN', 'ONECARD_REVIEW_ADMIN_PASSWORD', 'ONECARD_REVIEW_USER_PASSWORD',
    'ONECARD_RISK_MANAGEMENT_TEST_URL', 'ONECARD_RISK_MANAGEMENT_TEST_USER',
    'ONECARD_RISK_MANAGEMENT_TEST_PASSWORD', 'ONECARD_RISK_MANAGEMENT_TEST_SCHEMA')
$previous = @{}
foreach ($key in $envNames) { $previous[$key] = [Environment]::GetEnvironmentVariable($key, 'Process') }

function Invoke-Remote([string]$Command) {
    $result = ssh -o BatchMode=yes $SshTarget $Command
    if ($LASTEXITCODE -ne 0) { throw 'Remote identity smoke operation failed.' }
    return $result
}

try {
    New-Item -ItemType Directory -Path $localDir | Out-Null
    $env:ONECARD_REVIEW_ADMIN_PASSWORD = [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(24))
    $env:ONECARD_REVIEW_USER_PASSWORD = [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(24))
    $realm = @{
        realm = 'onecard-dev'; enabled = $true
        roles = @{ realm = @(@{ name = 'onecard-admin' }) }
        users = @(
            @{ username = 'reviewer'; enabled = $true; email = 'reviewer@example.invalid'; emailVerified = $true; firstName = 'Test'; lastName = 'Reviewer'; realmRoles = @('onecard-admin'); credentials = @(@{ type = 'password'; value = $env:ONECARD_REVIEW_ADMIN_PASSWORD; temporary = $false }) },
            @{ username = 'reader'; enabled = $true; email = 'reader@example.invalid'; emailVerified = $true; firstName = 'Test'; lastName = 'Reader'; credentials = @(@{ type = 'password'; value = $env:ONECARD_REVIEW_USER_PASSWORD; temporary = $false }) }
        )
        clientScopes = @('onecard.account.review', 'onecard.risk.rules.manage' | ForEach-Object {
            @{ name = $_; protocol = 'openid-connect'; attributes = @{ 'include.in.token.scope' = 'true' } }
        })
        clients = @(
            @{ clientId = 'onecard-account-service'; enabled = $true; publicClient = $true; protocol = 'openid-connect'; standardFlowEnabled = $false },
            @{ clientId = 'onecard-risk-service'; enabled = $true; publicClient = $true; protocol = 'openid-connect'; standardFlowEnabled = $false },
            @{
                clientId = 'onecard-review-test'; enabled = $true; publicClient = $true; protocol = 'openid-connect'
                standardFlowEnabled = $false; directAccessGrantsEnabled = $true; fullScopeAllowed = $true
                optionalClientScopes = @('onecard.account.review', 'onecard.risk.rules.manage')
                protocolMappers = @(
                    @{ name = 'subject'; protocol = 'openid-connect'; protocolMapper = 'oidc-sub-mapper'; config = @{
                        'access.token.claim' = 'true'; 'id.token.claim' = 'true' } },
                    @{ name = 'account-audience'; protocol = 'openid-connect'; protocolMapper = 'oidc-audience-mapper'; config = @{
                        'included.client.audience' = 'onecard-account-service'; 'access.token.claim' = 'true'; 'id.token.claim' = 'false' } },
                    @{ name = 'risk-audience'; protocol = 'openid-connect'; protocolMapper = 'oidc-audience-mapper'; config = @{
                        'included.client.audience' = 'onecard-risk-service'; 'access.token.claim' = 'true'; 'id.token.claim' = 'false' } },
                    @{ name = 'realm-roles'; protocol = 'openid-connect'; protocolMapper = 'oidc-usermodel-realm-role-mapper'; config = @{
                        'access.token.claim' = 'true'; 'id.token.claim' = 'false'; 'claim.name' = 'realm_access.roles';
                        'jsonType.label' = 'String'; 'multivalued' = 'true' } }
                )
            }
        )
    }
    [IO.File]::WriteAllText($realmPath, ($realm | ConvertTo-Json -Depth 30), [Text.UTF8Encoding]::new($false))
    Invoke-Remote "mkdir -m 700 '$remoteDir'" | Out-Null
    scp -q $realmPath ("${SshTarget}:$remoteDir/realm.json")
    if ($LASTEXITCODE -ne 0) { throw 'Unable to transfer the temporary identity realm.' }
    Invoke-Remote "chmod 600 '$remoteDir/realm.json'" | Out-Null
    $image = Invoke-Remote 'docker inspect -f "{{.Config.Image}}" onecard-dev-keycloak-phase2'
    Invoke-Remote "docker run -d --name '$name' --network '$Network' --memory 1g --cpus 1.5 -e KC_HTTP_ENABLED=true -e KC_HOSTNAME=http://${name}:8080 -e KC_HOSTNAME_STRICT=false -e 'JAVA_OPTS_APPEND=-Xms256m -Xmx640m' -v '$remoteDir/realm.json:/opt/keycloak/data/import/realm.json:ro' '$image' start-dev --import-realm" | Out-Null
    $ip = Invoke-Remote "docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' '$name'"
    $tunnelArguments = @('-o', 'BatchMode=yes', '-o', 'ExitOnForwardFailure=yes', '-N', '-L', "127.0.0.1:32990:${ip}:8080")
    if ($OceanBase) {
        $schemaCreated = $true
        $env:ONECARD_RISK_MANAGEMENT_TEST_PASSWORD = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24))
        "CREATE DATABASE $database; CREATE USER '$databaseUser' IDENTIFIED BY '$env:ONECARD_RISK_MANAGEMENT_TEST_PASSWORD'; GRANT SELECT,INSERT,UPDATE,DELETE ON $database.* TO '$databaseUser';" |
            ssh -o BatchMode=yes $SshTarget 'docker exec -i onecard-dev-onecard-oceanbase-1 obclient -h 127.0.0.1 -u root@onecard -P 2881' | Out-Null
        if ($LASTEXITCODE -ne 0) { throw 'Unable to prepare the isolated risk identity schema.' }
        $databaseIp = Invoke-Remote 'docker inspect -f "{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}" onecard-dev-onecard-oceanbase-1'
        $tunnelArguments += @('-L', "127.0.0.1:32991:${databaseIp}:2881")
        $env:ONECARD_RISK_MANAGEMENT_TEST_URL = "jdbc:mysql://127.0.0.1:32991/$database"
        $env:ONECARD_RISK_MANAGEMENT_TEST_USER = "$databaseUser@onecard"
        $env:ONECARD_RISK_MANAGEMENT_TEST_SCHEMA = $database
    }
    $tunnel = Start-Process ssh -WindowStyle Hidden -PassThru -ArgumentList ($tunnelArguments + @($SshTarget))
    $ready = $false
    for ($attempt = 0; $attempt -lt 120; $attempt++) {
        Start-Sleep -Seconds 2
        if ($tunnel.HasExited) { throw 'Identity SSH tunnel terminated.' }
        try {
            $null = Invoke-RestMethod -Uri 'http://127.0.0.1:32990/realms/onecard-dev/.well-known/openid-configuration' -TimeoutSec 2
            $ready = $true
            break
        } catch { continue }
    }
    if (-not $ready) { throw 'Temporary identity provider did not become ready.' }
    $env:ONECARD_REVIEW_KEYCLOAK_IT_ENABLED = 'true'
    $env:ONECARD_REVIEW_IDP_ISSUER = "http://${name}:8080/realms/onecard-dev"
    $env:ONECARD_REVIEW_IDP_JWKS = 'http://127.0.0.1:32990/realms/onecard-dev/protocol/openid-connect/certs'
    $env:ONECARD_REVIEW_IDP_TOKEN = 'http://127.0.0.1:32990/realms/onecard-dev/protocol/openid-connect/token'
    & (Join-Path $PSScriptRoot '../mvnw.cmd') -q -pl services/onecard-account-service,services/onecard-risk-service -am '-Dtest=ReviewUserKeycloakIntegrationTest,RiskManagementKeycloakIntegrationTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
    if ($LASTEXITCODE -ne 0) { throw 'Review user Keycloak integration failed.' }
    Write-Output 'Review and risk management user Keycloak authorization smoke passed.'
} finally {
    if ($tunnel -and -not $tunnel.HasExited) { Stop-Process -Id $tunnel.Id }
    ssh -o BatchMode=yes $SshTarget "docker rm -f '$name' >/dev/null 2>&1; rm -f '$remoteDir/realm.json'; rmdir '$remoteDir' 2>/dev/null || true" | Out-Null
    if ($schemaCreated -and $database -match '^onecard_risk_user_[a-f0-9]{12}$') {
        "DROP DATABASE IF EXISTS $database; DROP USER IF EXISTS '$databaseUser';" | ssh -o BatchMode=yes $SshTarget 'docker exec -i onecard-dev-onecard-oceanbase-1 obclient -h 127.0.0.1 -u root@onecard -P 2881' | Out-Null
        if ($LASTEXITCODE -ne 0) { Write-Warning 'Unable to remove isolated risk identity resources.' }
    }
    if (Test-Path -LiteralPath $realmPath) { Remove-Item -LiteralPath $realmPath -Force }
    if (Test-Path -LiteralPath $localDir) { Remove-Item -LiteralPath $localDir -Force }
    foreach ($key in $envNames) { [Environment]::SetEnvironmentVariable($key, $previous[$key], 'Process') }
}
