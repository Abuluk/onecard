param(
    [ValidateRange(1, 1000)]
    [int] $AccountsPerSite = 240,
    [string] $ExistingData = "",
    [ValidateRange(1, 10000)]
    [int] $RefundOriginalsPerSite = 240,
    [ValidatePattern('^(?!0+\.00$)\d{1,17}\.\d{2}$')]
    [string] $ExistingAccountCredit = "",
    [ValidatePattern('^[a-zA-Z0-9][a-zA-Z0-9_.-]*$')]
    [string] $AccountContainer = "onecard-dev-account-phase2",
    [ValidateRange(1, 65535)]
    [int] $ManagementPort = 8082,
    [ValidatePattern('^[a-zA-Z0-9][a-zA-Z0-9_.-]*$')]
    [string] $KeycloakContainer = "onecard-dev-keycloak-phase2",
    [string] $SshTarget = "admin1@192.168.0.41"
)

$ErrorActionPreference = "Stop"
$remoteCredentialPath = "/home/admin1/onecard-dev/phase2/credentials/client-secrets.json"
$siteIds = @("site-1", "site-2", "site-3", "site-4")
$expectedKeycloakIssuer = if ($KeycloakContainer -like "*perf*") {
    "http://keycloak-phase2-perf:8080/realms/onecard-dev"
} else {
    "http://keycloak:8080/realms/onecard-dev"
}
$runId = [guid]::NewGuid().ToString("N")
$outputDirectory = Join-Path (Resolve-Path (Join-Path $PSScriptRoot "../artifacts")).Path `
    "phase2-account-load-$runId"
$dataPath = Join-Path $outputDirectory "account-ledger.json"
$tunnel = $null

function Get-FreePort {
    $listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
    $listener.Start()
    $port = $listener.LocalEndpoint.Port
    $listener.Stop()
    return $port
}

function New-ServiceToken([string] $ClientId, [string] $Scope, [string] $TokenUri, $Secrets) {
    $response = Invoke-RestMethod -Method Post -Uri $TokenUri `
        -ContentType "application/x-www-form-urlencoded" -TimeoutSec 20 -Body @{
            grant_type = "client_credentials"
            client_id = $ClientId
            client_secret = $Secrets[$ClientId]
            scope = $Scope
        }
    $parts = $response.access_token.Split(".")
    $payload = $parts[1].Replace("-", "+").Replace("_", "/")
    $payload += "=" * ((4 - ($payload.Length % 4)) % 4)
    $claims = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($payload)) | ConvertFrom-Json
    $audiences = @($claims.aud)
    if ($claims.iss -ne $expectedKeycloakIssuer -or
        $claims.azp -ne $ClientId -or
        $claims.exp -le [DateTimeOffset]::UtcNow.ToUnixTimeSeconds() -or
        $audiences -notcontains "onecard-account-service" -or
        $claims.scope -notmatch [regex]::Escape($Scope)) {
        throw "Keycloak returned a token that did not match the expected service authorization."
    }
    return [pscustomobject]@{
        clientId = $ClientId
        scope = $Scope
        tokenUri = $TokenUri
        secrets = $Secrets
        value = $response.access_token
        expiresAt = [long]$claims.exp
    }
}

function Invoke-AccountApi([string] $Method, [string] $BaseUrl, [string] $Path, $Token, $Body) {
    if ($Token.expiresAt -le ([DateTimeOffset]::UtcNow.ToUnixTimeSeconds() + 30)) {
        $freshToken = New-ServiceToken $Token.clientId $Token.scope $Token.tokenUri $Token.secrets
        $Token.value = $freshToken.value
        $Token.expiresAt = $freshToken.expiresAt
    }
    $parameters = @{
        Method = $Method
        Uri = "$BaseUrl$Path"
        Headers = @{ Authorization = "Bearer $($Token.value)" }
        TimeoutSec = 20
    }
    if ($null -ne $Body) {
        $parameters.ContentType = "application/json"
        $parameters.Body = $Body | ConvertTo-Json -Compress -Depth 8
    }
    $response = Invoke-RestMethod @parameters
    if ($response.code -ne "SUCCESS") {
        throw "The account API rejected a synthetic fixture operation."
    }
    return $response.data
}

function Save-PerformanceData($Accounts, $RefundOriginals) {
    $document = @{ accounts = @($Accounts); refundOriginals = @($RefundOriginals) } |
        ConvertTo-Json -Depth 8
    [IO.File]::WriteAllText($dataPath, $document, [Text.UTF8Encoding]::new($false))
}

try {
    $secretsJson = ssh -o BatchMode=yes $SshTarget "cat $remoteCredentialPath"
    if ($LASTEXITCODE -ne 0) {
        throw "Unable to read the server-side test client credentials."
    }
    $clientSecrets = $secretsJson | ConvertFrom-Json -AsHashtable
    $requiredClients = @("onecard-transaction-to-account")
    if (-not $ExistingData) {
        $requiredClients += @("onecard-payment-adapter-to-account", "onecard-phase2-card-fixture")
    } elseif ($ExistingAccountCredit) {
        $requiredClients += "onecard-payment-adapter-to-account"
    }
    foreach ($clientId in $requiredClients) {
        if (-not $clientSecrets[$clientId]) {
            throw "The private server credential file is missing a required Phase 2 client."
        }
    }

    $keycloakIp = (ssh -o BatchMode=yes $SshTarget `
        "docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' $KeycloakContainer").Trim()
    $accountIp = (ssh -o BatchMode=yes $SshTarget `
        "docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' $AccountContainer").Trim()
    if ($LASTEXITCODE -ne 0 -or -not $keycloakIp -or -not $accountIp) {
        throw "Unable to resolve the Phase 2 private service addresses."
    }

    $localKeycloakPort = Get-FreePort
    $localAccountPort = Get-FreePort
    $localManagementPort = $localAccountPort
    $keycloakForward = "127.0.0.1:$localKeycloakPort`:$keycloakIp`:8080"
    $accountForward = "127.0.0.1:$localAccountPort`:$accountIp`:8082"
    $tunnelArguments = @(
        "-N", "-o", "BatchMode=yes", "-o", "ExitOnForwardFailure=yes",
        "-L", $keycloakForward, "-L", $accountForward
    )
    if ($ManagementPort -ne 8082) {
        $localManagementPort = Get-FreePort
        $managementForward = "127.0.0.1:$localManagementPort`:$accountIp`:$ManagementPort"
        $tunnelArguments += @("-L", $managementForward)
    }
    $tunnelArguments += $SshTarget
    $tunnel = Start-Process -FilePath "ssh" -ArgumentList $tunnelArguments -PassThru -WindowStyle Hidden

    $baseUrl = "http://127.0.0.1:$localAccountPort"
    $tokenUri = "http://127.0.0.1:$localKeycloakPort/realms/onecard-dev/protocol/openid-connect/token"
    $tunnelReady = $false
    for ($attempt = 0; $attempt -lt 40; $attempt++) {
        if ($tunnel.HasExited) {
            throw "The SSH tunnel exited before becoming ready."
        }
        try {
            $health = Invoke-RestMethod -Uri "http://127.0.0.1:$localManagementPort/actuator/health" -TimeoutSec 3
            if ($health.status -eq "UP") {
                $tunnelReady = $true
                break
            }
        } catch {
            Start-Sleep -Milliseconds 250
        }
    }
    if (-not $tunnelReady) {
        throw "The account service did not respond through the SSH tunnel."
    }

    $debitToken = New-ServiceToken "onecard-transaction-to-account" `
        "onecard.account.funds.debit" $tokenUri $clientSecrets
    if ($ExistingData) {
        $cardToken = $null
        $creditToken = if ($ExistingAccountCredit) {
            New-ServiceToken "onecard-payment-adapter-to-account" `
                "onecard.account.funds.credit" $tokenUri $clientSecrets
        } else { $null }
        $reverseToken = $null
    } else {
        $cardToken = New-ServiceToken "onecard-phase2-card-fixture" `
            "onecard.account.card.manage" $tokenUri $clientSecrets
        $creditToken = New-ServiceToken "onecard-payment-adapter-to-account" `
            "onecard.account.funds.credit" $tokenUri $clientSecrets
        $reverseToken = New-ServiceToken "onecard-payment-adapter-to-account" `
            "onecard.account.funds.reverse" $tokenUri $clientSecrets

        $wrongScope = Invoke-WebRequest -Method Post `
            -Uri "$baseUrl/api/account/internal/v1/funds/credits" `
            -Headers @{ Authorization = "Bearer $($debitToken.value)" } `
            -ContentType "application/json" -Body "{}" -SkipHttpErrorCheck -TimeoutSec 10
        if ($wrongScope.StatusCode -ne 403) {
            throw "The account API did not reject a caller with the wrong operation scope."
        }
        $cardRoute = Invoke-WebRequest -Method Post -Uri "$baseUrl/api/account/internal/v1/cards" `
            -Headers @{ Authorization = "Bearer $($cardToken.value)" } `
            -ContentType "application/json" -Body "{}" -SkipHttpErrorCheck -TimeoutSec 10
        $reverseRoute = Invoke-WebRequest -Method Post `
            -Uri "$baseUrl/api/account/internal/v1/funds/reversals" `
            -Headers @{ Authorization = "Bearer $($reverseToken.value)" } `
            -ContentType "application/json" -Body "{}" -SkipHttpErrorCheck -TimeoutSec 10
        if ($cardRoute.StatusCode -ne 400 -or $reverseRoute.StatusCode -ne 400) {
            throw "A card management or reversal caller failed its authorized API validation check."
        }
    }

    New-Item -ItemType Directory -Path $outputDirectory -Force | Out-Null
    $accounts = [Collections.Generic.List[object]]::new()
    $refundOriginals = [Collections.Generic.List[object]]::new()
    if ($ExistingData) {
        $existing = Get-Content -LiteralPath (Resolve-Path -LiteralPath $ExistingData) -Raw | ConvertFrom-Json
        foreach ($siteId in $siteIds) {
            $siteAccounts = @($existing.accounts | Where-Object { $_.siteId -eq $siteId })
            if ($siteAccounts.Count -eq 0 -or @($siteAccounts | Where-Object { -not $_.accountId -or -not $_.cardId }).Count -gt 0) {
                throw "Existing data must contain valid account/card pairs for each of the four sites."
            }
            foreach ($account in $siteAccounts) {
                $accounts.Add($account)
            }
        }
        if ($ExistingAccountCredit) {
            foreach ($account in $accounts) {
                $sourceRef = "p2-$runId-fund-$($account.accountId)"
                $null = Invoke-AccountApi "Post" $baseUrl "/api/account/internal/v1/funds/credits" $creditToken @{
                    operationId = $sourceRef
                    accountId = $account.accountId
                    amount = $ExistingAccountCredit
                    currency = "CNY"
                    sourceType = "PERF_FIXTURE"
                    sourceRef = $sourceRef
                }
            }
        }
        Save-PerformanceData $accounts $refundOriginals
        $total = $RefundOriginalsPerSite * $siteIds.Count
        $completed = 0
        foreach ($siteId in $siteIds) {
            $siteAccounts = @($accounts | Where-Object { $_.siteId -eq $siteId })
            for ($siteIndex = 0; $siteIndex -lt $RefundOriginalsPerSite; $siteIndex++) {
                $account = $siteAccounts[$siteIndex % $siteAccounts.Count]
                $serial = $completed.ToString("D6")
                $originalOperationId = "p2-$runId-original-debit-$serial"
                $null = Invoke-AccountApi "Post" $baseUrl "/api/account/internal/v1/funds/debits" $debitToken @{
                    operationId = $originalOperationId
                    accountId = $account.accountId
                    cardId = $account.cardId
                    amount = "0.01"
                    currency = "CNY"
                    sourceType = "PERF_FIXTURE"
                    sourceRef = "p2-$runId-debit-source-$serial"
                }
                $refundOriginals.Add([pscustomobject]@{
                    siteId = $siteId
                    operationId = $originalOperationId
                    accountId = $account.accountId
                })
                $completed++
                if (($completed % 20) -eq 0 -or $completed -eq $total) {
                    Save-PerformanceData $accounts $refundOriginals
                    Write-Output "Created $completed of $total posted refund originals."
                }
            }
        }
        Write-Output "Performance data: $dataPath"
        Write-Output "Site distribution: $RefundOriginalsPerSite refund originals per site across four sites."
        Write-Output "Tokens were obtained from the server-side clients, used in memory only, and were not written to disk or output."
        return
    }
    Save-PerformanceData $accounts $refundOriginals
    $total = $AccountsPerSite * $siteIds.Count
    $completed = 0
    foreach ($siteId in $siteIds) {
        for ($siteIndex = 0; $siteIndex -lt $AccountsPerSite; $siteIndex++) {
            $serial = $completed.ToString("D6")
            $subjectRef = [guid]::NewGuid().ToString("D")
            $account = Invoke-AccountApi "Post" $baseUrl "/api/account/internal/v1/accounts" $cardToken @{
                operationId = "p2-$runId-account-$serial"
                subjectSource = "phase2-performance-fixture"
                subjectRef = $subjectRef
                currency = "CNY"
            }
            $card = Invoke-AccountApi "Post" $baseUrl "/api/account/internal/v1/cards" $cardToken @{
                operationId = "p2-$runId-card-$serial"
                issuer = "phase2-performance-fixture"
                cardToken = "phase2-opaque-$([guid]::NewGuid().ToString('N'))"
            }
            $null = Invoke-AccountApi "Put" $baseUrl `
                "/api/account/internal/v1/accounts/$($account.accountId)/cards/$($card.cardId)" $cardToken @{
                    operationId = "p2-$runId-bind-$serial"
                    reason = "Synthetic Stage 2 load fixture"
                }
            $null = Invoke-AccountApi "Post" $baseUrl "/api/account/internal/v1/funds/credits" $creditToken @{
                operationId = "p2-$runId-credit-$serial"
                accountId = $account.accountId
                amount = "10.00"
                currency = "CNY"
                sourceType = "PERF_FIXTURE"
                sourceRef = "p2-$runId-credit-source-$serial"
            }
            $originalOperationId = "p2-$runId-original-debit-$serial"
            $null = Invoke-AccountApi "Post" $baseUrl "/api/account/internal/v1/funds/debits" $debitToken @{
                operationId = $originalOperationId
                accountId = $account.accountId
                cardId = $card.cardId
                amount = "0.01"
                currency = "CNY"
                sourceType = "PERF_FIXTURE"
                sourceRef = "p2-$runId-debit-source-$serial"
            }

            $accounts.Add([pscustomobject]@{
                siteId = $siteId
                accountId = $account.accountId
                cardId = $card.cardId
            })
            $refundOriginals.Add([pscustomobject]@{
                siteId = $siteId
                operationId = $originalOperationId
                accountId = $account.accountId
            })
            $completed++
            if (($completed % 20) -eq 0 -or $completed -eq $total) {
                Save-PerformanceData $accounts $refundOriginals
                Write-Output "Created $completed of $total synthetic accounts/cards with opening balance and posted refund original."
            }
        }
    }

    if ($accounts.Count -ne $total -or $refundOriginals.Count -ne $total) {
        throw "The synthetic performance dataset is incomplete."
    }
    Write-Output "Performance data: $dataPath"
    Write-Output "Site distribution: $AccountsPerSite accounts per site across four sites."
    Write-Output "Tokens were obtained from the server-side clients, used in memory only, and were not written to disk or output."
} finally {
    if ($tunnel -and -not $tunnel.HasExited) {
        Stop-Process -Id $tunnel.Id -Force
    }
}
