param(
    [Parameter(Mandatory = $true)]
    [string] $ContainerImage
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repositoryRoot = Split-Path -Parent $PSScriptRoot
$runId = [guid]::NewGuid().ToString('N').Substring(0, 10)
$containerName = "phase7-s3-lock-$runId"
$accessKey = "phase7$runId"
$secretKey = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24))
$containerStarted = $false
$oldEnvironment = @{}

try {
    Set-Location $repositoryRoot
    $portProbe = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, 0)
    $portProbe.Start()
    $port = ([System.Net.IPEndPoint] $portProbe.LocalEndpoint).Port
    $portProbe.Stop()

    & docker run --detach --name $containerName --network bridge --publish "127.0.0.1:${port}:9000" `
        --env "MINIO_ROOT_USER=$accessKey" --env "MINIO_ROOT_PASSWORD=$secretKey" `
        $ContainerImage minio server /data --console-address ":9001" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Could not start the temporary S3-compatible object-lock service.' }
    $containerStarted = $true

    $deadline = [DateTime]::UtcNow.AddSeconds(30)
    $ready = $false
    while ([DateTime]::UtcNow -lt $deadline -and -not $ready) {
        $client = [System.Net.Sockets.TcpClient]::new()
        try { $client.Connect('127.0.0.1', $port); $ready = $client.Connected }
        catch { Start-Sleep -Milliseconds 250 }
        finally { $client.Dispose() }
    }
    if (-not $ready) { throw 'The temporary S3-compatible object-lock service did not become ready.' }

    $values = @{
        PHASE7_S3_OBJECT_LOCK_ENDPOINT = "http://127.0.0.1:$port"
        PHASE7_S3_OBJECT_LOCK_ACCESS_KEY = $accessKey
        PHASE7_S3_OBJECT_LOCK_SECRET_KEY = $secretKey
    }
    foreach ($entry in $values.GetEnumerator()) {
        $oldEnvironment[$entry.Key] = [Environment]::GetEnvironmentVariable($entry.Key, 'Process')
        [Environment]::SetEnvironmentVariable($entry.Key, $entry.Value, 'Process')
    }

    $mavenArguments = @(
        '--batch-mode', '--no-transfer-progress',
        '-pl', 'services/onecard-access-service', '-am',
        '-Dtest=AccessS3ObjectLockIntegrationTest',
        '-Dsurefire.failIfNoSpecifiedTests=false',
        'test'
    )
    & .\mvnw.cmd @mavenArguments
    if ($LASTEXITCODE -ne 0) { throw 'S3 Object Lock creation, COMPLIANCE retention, readback, or delete-denial test failed.' }
    Write-Output "S3 Object Lock COMPLIANCE version test passed against $ContainerImage."
} finally {
    foreach ($key in $oldEnvironment.Keys) {
        [Environment]::SetEnvironmentVariable($key, $oldEnvironment[$key], 'Process')
    }
    if ($containerStarted) { & docker rm --force $containerName | Out-Null }
}
