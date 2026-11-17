$authTargetScript = Join-Path $PSScriptRoot "../../scripts/phase2-account-performance-auth.ps1"
. (Resolve-Path -LiteralPath $authTargetScript).Path

Describe "Phase 2 performance Keycloak selection" {
    It "uses the development Keycloak for the main account issuer" {
        Resolve-Phase2KeycloakContainer "http://keycloak:8080/realms/onecard-dev" |
            Should Be "onecard-dev-keycloak-phase2"
    }

    It "uses the isolated Keycloak for the performance account issuer" {
        Resolve-Phase2KeycloakContainer "http://keycloak-phase2-perf:8080/realms/onecard-dev" |
            Should Be "onecard-dev-keycloak-perf-phase2"
    }

    It "rejects an issuer without a known matching Keycloak" {
        $threw = $false
        try {
            Resolve-Phase2KeycloakContainer "http://unexpected-keycloak:8080/realms/onecard-dev"
        } catch {
            $threw = $true
        }
        $threw | Should Be $true
    }
}
