$ErrorActionPreference = 'Stop'
Push-Location (Join-Path $PSScriptRoot '..')
try {
    # Generate a per-installation key outside the checkout; retain it across service restarts.
    $keyDir = Join-Path $env:LOCALAPPDATA 'AirlinePhase2'
    $keyFile = Join-Path $keyDir 'signing-key'
    if (!(Test-Path -LiteralPath $keyFile)) {
        [void][IO.Directory]::CreateDirectory($keyDir)
        $bytes = New-Object byte[] 64
        $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
        try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
        [IO.File]::WriteAllText($keyFile,[Convert]::ToBase64String($bytes))
    }
    $env:AIRLINE_PHASE2_SECRET = [IO.File]::ReadAllText($keyFile)
    docker compose -f compose.phase1.yaml -f compose.phase2.yaml -f compose.phase3.yaml -f compose.phase4.yaml -f compose.phase5.yaml -f compose.phase6.yaml up -d
    if ($LASTEXITCODE) { throw 'Compose startup failed' }
    # Bind-mounted JARs must be reopened after Maven replaces their content.
    docker compose -f compose.phase1.yaml -f compose.phase2.yaml -f compose.phase3.yaml -f compose.phase4.yaml -f compose.phase5.yaml -f compose.phase6.yaml up -d --force-recreate --no-deps discovery gateway user core location flight fare inventory booking payment notification
    if ($LASTEXITCODE) { throw 'Application refresh failed' }
} finally {
    Remove-Item Env:AIRLINE_PHASE2_SECRET -ErrorAction SilentlyContinue
    Pop-Location
}
