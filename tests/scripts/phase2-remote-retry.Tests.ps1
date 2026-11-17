$retryTargetScript = Join-Path $PSScriptRoot "../../scripts/phase2-remote-retry.ps1"
. (Resolve-Path -LiteralPath $retryTargetScript).Path

Describe "Phase 2 remote sampling retry" {
    It "retries a transient SSH connection timeout and returns the next sample" {
        $state = [pscustomobject]@{ attempts = 0 }

        $result = Invoke-Phase2WithTransientSshRetry -RetryDelayMilliseconds 0 -Operation {
            $state.attempts++
            if ($state.attempts -eq 1) {
                throw "Remote Phase 2 operation failed: ssh: connect to host 192.0.2.1 port 22: Connection timed out"
            }
            "sample"
        }

        $result | Should Be "sample"
        $state.attempts | Should Be 2
    }

    It "does not retry a remote command failure" {
        $state = [pscustomobject]@{ attempts = 0 }
        $failure = $null

        try {
            Invoke-Phase2WithTransientSshRetry -RetryDelayMilliseconds 0 -Operation {
                $state.attempts++
                throw "Remote Phase 2 operation failed: docker stats returned exit code 1"
            }
        } catch {
            $failure = $_.Exception.Message
        }

        $failure | Should Be "Remote Phase 2 operation failed: docker stats returned exit code 1"
        $state.attempts | Should Be 1
    }
}
