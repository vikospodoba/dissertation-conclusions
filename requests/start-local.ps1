param(
    [string]$PreviousProject = 'C:\Users\podob\Documents\Codex\2026-12-01\yf\outputs\dissertation-conclusions',
    [string]$JavaHomePath = 'C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\jbr',
    [string]$PostgresBin = 'C:\Program Files\PostgreSQL\18\bin'
)
$ErrorActionPreference = 'Stop'
$projectPath = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$jar = Join-Path $projectPath 'target\dissertation-conclusions-0.0.1-SNAPSHOT.jar'
$databasePath = Join-Path $PreviousProject '.local\postgres'
foreach ($path in @($jar, (Join-Path $JavaHomePath 'bin\java.exe'), (Join-Path $PostgresBin 'pg_isready.exe'), (Join-Path $databasePath 'PG_VERSION'))) {
    if (-not (Test-Path -LiteralPath $path)) { throw "Required local file is missing: $path" }
}
try {
    $health = Invoke-RestMethod 'http://127.0.0.1:8080/actuator/health' -TimeoutSec 3
} catch { $health = $null }
if ($health -and $health.status -eq 'UP') {
    throw 'Port 8080 already serves an application. Stop its Java terminal before starting this build; no process was stopped automatically.'
}
$runtimePath = Join-Path $projectPath '.local\runtime'
New-Item -ItemType Directory -Path $runtimePath -Force | Out-Null
& (Join-Path $PostgresBin 'pg_isready.exe') -h 127.0.0.1 -p 5433 -q
if ($LASTEXITCODE -ne 0) {
    # Reuse the existing database so snapshots, manual edits and history remain available.
    # This script does not copy, restore, initialize or drop any database.
    $databaseProcess = Start-Process -FilePath (Join-Path $PostgresBin 'postgres.exe') `
        -ArgumentList @('-D', ('"' + $databasePath + '"'), '-h', '127.0.0.1', '-p', '5433') `
        -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput (Join-Path $runtimePath 'postgres-out.log') `
        -RedirectStandardError (Join-Path $runtimePath 'postgres-error.log')
    $ready = $false
    for ($attempt=0; $attempt -lt 30; $attempt++) {
        & (Join-Path $PostgresBin 'pg_isready.exe') -h 127.0.0.1 -p 5433 -q
        if ($LASTEXITCODE -eq 0) { $ready=$true; break }
        if ($databaseProcess.HasExited) { break }
        Start-Sleep -Milliseconds 500
    }
    if (-not $ready) { throw "Database did not start. Inspect $runtimePath\postgres-error.log. Existing data was not replaced." }
}
$env:JAVA_HOME = $JavaHomePath
$localSettings = Join-Path $projectPath '.env.local-demo'
if (Test-Path -LiteralPath $localSettings) {
    foreach ($line in Get-Content -LiteralPath $localSettings) {
        if ($line -match '^(DB_URL|DB_USER|DB_PASSWORD)=(.*)$' -and -not [Environment]::GetEnvironmentVariable($Matches[1], 'Process')) {
            [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2], 'Process')
        }
    }
}
if (-not $env:DB_PASSWORD) { throw 'Set DB_PASSWORD in the environment or ignored .env.local-demo before starting the existing database.' }
if (-not $env:DB_URL) { $env:DB_URL = 'jdbc:postgresql://127.0.0.1:5433/dissertation_conclusions_demo' }
if (-not $env:DB_USER) { $env:DB_USER = 'dissertation_test' }
. (Join-Path $PSScriptRoot 'load-ocr-settings.ps1') -OcrProjectPath $projectPath
if (-not $env:DOCUMENTS_OCR_ENGINE) { $env:DOCUMENTS_OCR_ENGINE = 'tesseract' }
$ocr = Join-Path $PreviousProject '.local\tesseract\tesseract.exe'
if (Test-Path -LiteralPath $ocr) { $env:DOCUMENTS_OCR_EXECUTABLE=$ocr; $env:OMP_THREAD_LIMIT='1' }
Write-Host "Application build: $jar"
Write-Host "Existing PostgreSQL data: $databasePath"
Write-Host 'Open http://localhost:8080/ after startup. Keep this terminal open.'
Push-Location -LiteralPath $projectPath
try { & (Join-Path $JavaHomePath 'bin\java.exe') -jar $jar --spring.profiles.active=postgres }
finally { Pop-Location }
