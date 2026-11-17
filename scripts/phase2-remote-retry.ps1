function Invoke-Phase2WithTransientSshRetry {
    param(
        [Parameter(Mandatory = $true)] [scriptblock] $Operation,
        [ValidateRange(0, 60000)] [int] $RetryDelayMilliseconds = 5000
    )

    while ($true) {
        try {
            return & $Operation
        } catch {
            if ($_.Exception.Message -notmatch '(?i)ssh: connect to host .+ (Connection timed out|Connection reset|Connection refused|No route to host|Network is unreachable)') {
                throw
            }

            Write-Warning "Temporary SSH connection failure while sampling the remote Phase 2 run; retrying: $($_.Exception.Message)"
            Start-Sleep -Milliseconds $RetryDelayMilliseconds
        }
    }
}
