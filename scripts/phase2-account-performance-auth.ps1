function Resolve-Phase2KeycloakContainer([string] $IssuerUri) {
    $issuer = $null
    if (-not [Uri]::TryCreate($IssuerUri, [UriKind]::Absolute, [ref]$issuer) -or
        $issuer.Scheme -ne "http" -or $issuer.Port -ne 8080 -or
        $issuer.AbsolutePath -ne "/realms/onecard-dev") {
        throw "The account container has an unsupported Phase 2 issuer URI."
    }

    switch ($issuer.Host) {
        "keycloak" { return "onecard-dev-keycloak-phase2" }
        "keycloak-phase2-perf" { return "onecard-dev-keycloak-perf-phase2" }
        default { throw "No Phase 2 Keycloak matches the account container issuer." }
    }
}
