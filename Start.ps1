param(
    [switch]$InitializeDatabase,
    [int]$Port = 8080,
    [int]$DatabasePort = 5434,
    [string]$JavaHomePath = $env:JAVA_HOME,
    [string]$PostgresBin = 'C:\Program Files\PostgreSQL\18\bin'
)
$ErrorActionPreference = 'Stop'
if ($Port -lt 1024 -or $Port -gt 65535 -or $DatabasePort -lt 1024 -or $DatabasePort -gt 65535) { throw 'Ports must be between 1024 and 65535.' }
$projectPath = [IO.Path]::GetFullPath($PSScriptRoot)
. (Join-Path $projectPath 'requests\load-ocr-settings.ps1') -OcrProjectPath $projectPath
$jarPath = Join-Path $projectPath 'target\dissertation-conclusions-0.0.1-SNAPSHOT.jar'
$configPath = Join-Path $projectPath '.env.standalone'
$runtimePath = Join-Path $projectPath '.local\standalone'
$databasePath = Join-Path $runtimePath 'postgres'
if (-not $JavaHomePath -and (Test-Path -LiteralPath 'C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\jbr\bin\java.exe')) {
    $JavaHomePath = 'C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\jbr'
}
$javaPath = if ($JavaHomePath) { Join-Path $JavaHomePath 'bin\java.exe' } else { (Get-Command java -ErrorAction Stop).Source }
foreach ($required in @($jarPath, $javaPath)) { if (-not (Test-Path -LiteralPath $required)) { throw "Required file missing: $required" } }
if (Test-Path -LiteralPath $configPath) {
    foreach ($line in Get-Content -LiteralPath $configPath) {
        if ($line -match '^(DB_URL|DB_USER|DB_PASSWORD|STANDALONE_DATABASE_PORT)=(.*)$' -and -not [Environment]::GetEnvironmentVariable($Matches[1], 'Process')) {
            [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2], 'Process')
        }
    }
}
$ownDatabaseUrl = "jdbc:postgresql://127.0.0.1:${DatabasePort}/dissertation_conclusions"
if ($env:STANDALONE_DATABASE_PORT) {
    $DatabasePort = [int]$env:STANDALONE_DATABASE_PORT
    if ($DatabasePort -lt 1024 -or $DatabasePort -gt 65535) { throw 'Invalid stored database port.' }
    $ownDatabaseUrl = "jdbc:postgresql://127.0.0.1:${DatabasePort}/dissertation_conclusions"
}
if (-not $env:DB_URL) {
    if (-not $InitializeDatabase) { throw 'Set DB_URL, DB_USER and DB_PASSWORD for an existing database, or use ./Start.ps1 -InitializeDatabase for a new independent database.' }
    foreach ($name in @('initdb.exe','postgres.exe','pg_ctl.exe','pg_isready.exe','createdb.exe','psql.exe')) {
        if (-not (Test-Path -LiteralPath (Join-Path $PostgresBin $name))) { throw "PostgreSQL tool missing: $name. Specify -PostgresBin." }
    }
    if (Test-Path -LiteralPath (Join-Path $databasePath 'PG_VERSION')) {
        throw 'A standalone database already exists but its connection settings are missing. Restore .env.standalone or set DB_URL, DB_USER and DB_PASSWORD. No data was changed.'
    }
    New-Item -ItemType Directory -Path $runtimePath -Force | Out-Null
    $passwordBytes = New-Object byte[] 32
    $random = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $random.GetBytes($passwordBytes) } finally { $random.Dispose() }
    $password = [Convert]::ToBase64String($passwordBytes)
    $passwordFile = Join-Path $runtimePath ('init-' + [guid]::NewGuid().ToString('N') + '.tmp')
    try {
        [IO.File]::WriteAllText($passwordFile, $password + [Environment]::NewLine)
        & (Join-Path $PostgresBin 'initdb.exe') -D $databasePath -U dissertation --auth=scram-sha-256 --encoding=UTF8 --pwfile=$passwordFile
        if ($LASTEXITCODE -ne 0) { throw 'Database initialization failed. Existing data was not replaced.' }
        $env:DB_URL = $ownDatabaseUrl; $env:DB_USER = 'dissertation'; $env:DB_PASSWORD = $password
        $env:STANDALONE_DATABASE_PORT = [string]$DatabasePort
        [IO.File]::WriteAllLines($configPath, @("DB_URL=$env:DB_URL", "DB_USER=$env:DB_USER", "DB_PASSWORD=$env:DB_PASSWORD", "STANDALONE_DATABASE_PORT=$DatabasePort"))
    } finally { if (Test-Path -LiteralPath $passwordFile) { Remove-Item -LiteralPath $passwordFile -Force } }
}
if (-not $env:DB_USER -or -not $env:DB_PASSWORD) { throw 'DB_USER and DB_PASSWORD are required. Passwords are never printed.' }
if ($env:DB_URL -eq $ownDatabaseUrl -and (Test-Path -LiteralPath (Join-Path $databasePath 'PG_VERSION'))) {
    foreach ($name in @('pg_ctl.exe','postgres.exe','psql.exe','createdb.exe')) {
        if (-not (Test-Path -LiteralPath (Join-Path $PostgresBin $name))) { throw "PostgreSQL tool missing: $name" }
    }
    & (Join-Path $PostgresBin 'pg_ctl.exe') status -D $databasePath *> $null
    if ($LASTEXITCODE -ne 0) {
        $databaseProcess = Start-Process -FilePath (Join-Path $PostgresBin 'postgres.exe') -WindowStyle Hidden -PassThru `
            -ArgumentList @('-D', ('"' + $databasePath + '"'), '-h', '127.0.0.1', '-p', [string]$DatabasePort) `
            -RedirectStandardOutput (Join-Path $runtimePath 'postgres-out.log') -RedirectStandardError (Join-Path $runtimePath 'postgres-error.log')
        $ready = $false
        for ($attempt=0; $attempt -lt 40; $attempt++) {
            & (Join-Path $PostgresBin 'pg_isready.exe') -h 127.0.0.1 -p $DatabasePort -q
            if ($LASTEXITCODE -eq 0) { $ready=$true; break }
            if ($databaseProcess.HasExited) { break }; Start-Sleep -Milliseconds 500
        }
        if (-not $ready) { throw "Database did not start. Inspect $runtimePath\postgres-error.log. No existing server was stopped." }
    }
    $previousPgPassword = $env:PGPASSWORD
    try {
        $env:PGPASSWORD = $env:DB_PASSWORD
        $exists = & (Join-Path $PostgresBin 'psql.exe') -X -w -h 127.0.0.1 -p $DatabasePort -U $env:DB_USER -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname='dissertation_conclusions'"
        if ($LASTEXITCODE -ne 0) { throw 'Could not verify the standalone database. Check connection settings.' }
        if ($exists -ne '1') {
            & (Join-Path $PostgresBin 'createdb.exe') -w -h 127.0.0.1 -p $DatabasePort -U $env:DB_USER -T template0 dissertation_conclusions
            if ($LASTEXITCODE -ne 0) { throw 'Could not create the standalone database.' }
        }
    } finally { $env:PGPASSWORD = $previousPgPassword }
}
$ocrCandidates = @((Join-Path $projectPath '.local\tesseract\tesseract.exe'), 'C:\Program Files\Tesseract-OCR\tesseract.exe')
if (-not $env:DOCUMENTS_OCR_EXECUTABLE) {
    foreach ($ocrPath in $ocrCandidates) { if (Test-Path -LiteralPath $ocrPath) { $env:DOCUMENTS_OCR_EXECUTABLE = $ocrPath; break } }
}
if ($env:DOCUMENTS_OCR_EXECUTABLE -eq $ocrCandidates[0] -and -not $env:TESSDATA_PREFIX) {
    # This Windows Tesseract build cannot locate language data through a Cyrillic absolute path.
    # Java runs with projectPath as its working directory; the relative data path is ASCII.
    $env:TESSDATA_PREFIX = '.local/tesseract/tessdata'
}
if (-not $env:OMP_THREAD_LIMIT) { $env:OMP_THREAD_LIMIT='1' }
Write-Host "Standalone application: $jarPath"
Write-Host "Open http://localhost:${Port}/ after startup. PostgreSQL keeps data between launches."
Write-Host 'Keep this terminal open. Ctrl+C stops Java; the local database remains running.'
Push-Location -LiteralPath $projectPath
try { & $javaPath -jar $jarPath --spring.profiles.active=postgres --server.address=127.0.0.1 "--server.port=$Port"; $runExit=$LASTEXITCODE }
finally { Pop-Location }
exit $runExit
