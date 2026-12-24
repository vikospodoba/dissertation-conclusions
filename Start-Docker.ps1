param([switch]$EnableGeneration)
$ErrorActionPreference='Stop'
if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {throw 'Install and start Docker Desktop (Linux containers).'}
$settings=Join-Path $PSScriptRoot '.env.docker'
if (-not (Test-Path -LiteralPath $settings)) {
    $bytes=New-Object byte[] 32
    $rng=[Security.Cryptography.RandomNumberGenerator]::Create()
    try {$rng.GetBytes($bytes)} finally {$rng.Dispose()}
    $password=[Convert]::ToBase64String($bytes)
    $example=[IO.File]::ReadAllText((Join-Path $PSScriptRoot 'docker.env.example'))
    $config=$example -replace '(?m)^DB_PASSWORD=\s*$',('DB_PASSWORD='+$password)
    [IO.File]::WriteAllText($settings,$config,[Text.UTF8Encoding]::new($false))
}
$values=@{}
foreach ($line in Get-Content -LiteralPath $settings) {
    if ($line -match '^([A-Z_]+)=(.*)$') {$values[$Matches[1]]=$Matches[2]}
}
$generationActive=$EnableGeneration -or $env:SYNTHESIS_ENABLED -eq 'true' -or (-not $env:SYNTHESIS_ENABLED -and $values['SYNTHESIS_ENABLED'] -eq 'true')
$model=if ($env:SYNTHESIS_MODEL) {$env:SYNTHESIS_MODEL} elseif ($values['SYNTHESIS_MODEL']) {$values['SYNTHESIS_MODEL']} else {'qwen3:8b'}
$composeArgs=@('compose','--env-file',$settings,'-f',(Join-Path $PSScriptRoot 'compose.docker.yaml'))
if ($generationActive) {$composeArgs+=@('--profile','generation')}
Push-Location -LiteralPath $PSScriptRoot
$previousSynthesis=$env:SYNTHESIS_ENABLED
$previousDbPassword=$env:DB_PASSWORD
try {
    # An explicitly empty process variable overrides --env-file in Compose.
    if (-not $env:DB_PASSWORD) {$env:DB_PASSWORD=$values['DB_PASSWORD']}
    if (-not $env:DB_PASSWORD) {throw 'DB_PASSWORD is empty. Set the password of this installation in .env.docker. No existing data was changed.'}
    if ($EnableGeneration) {
        # Persist only the non-secret switch so ordinary future launches keep the chosen mode.
        $config=[IO.File]::ReadAllText($settings) -replace '(?m)^SYNTHESIS_ENABLED=.*$','SYNTHESIS_ENABLED=true'
        [IO.File]::WriteAllText($settings,$config,[Text.UTF8Encoding]::new($false))
        $env:SYNTHESIS_ENABLED='true'
    }
    & docker @composeArgs up -d --wait --wait-timeout 240 app
    if ($LASTEXITCODE -ne 0) {throw 'Docker startup failed. Check docker compose logs; for a private image, sign in with access first.'}
    if ($generationActive) {
        # Ollama shares the app network namespace, so the model remains on loopback.
        # Recreate the sidecar after app replacement to attach it to the current namespace.
        & docker @composeArgs up -d --force-recreate --wait --wait-timeout 180 ollama
        if ($LASTEXITCODE -ne 0) {throw 'Could not start Ollama.'}
    }
    if ($EnableGeneration) {
        & docker @composeArgs exec -T ollama ollama pull $model
        if ($LASTEXITCODE -ne 0) {throw 'Model download failed. Existing data was preserved.'}
    }
    $port=8080
    $portLine=Get-Content -LiteralPath $settings | Where-Object {$_ -match '^APP_PORT=([0-9]+)$'} | Select-Object -Last 1
    if ($portLine -match '^APP_PORT=([0-9]+)$') {$port=[int]$Matches[1]}
    if ($env:APP_PORT) {$port=[int]$env:APP_PORT}
    Write-Host "Open http://localhost:${port}/ . Data is stored in a named PostgreSQL volume."
} finally {
    $env:SYNTHESIS_ENABLED=$previousSynthesis
    $env:DB_PASSWORD=$previousDbPassword
    Pop-Location
}
