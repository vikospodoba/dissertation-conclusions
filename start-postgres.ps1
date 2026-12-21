$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

# Read only the database settings; never execute .env as a script.
if (Test-Path -LiteralPath '.env') {
    foreach ($line in Get-Content -LiteralPath '.env') {
        if ($line -match '^(DB_PASSWORD|DB_PORT|DB_USER|DB_URL)=(.*)$') {
            [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2], 'Process')
        }
    }
}
if (-not $env:DB_PASSWORD) {
    throw 'Set DB_PASSWORD in the environment or .env before starting.'
}
if (-not $env:DB_URL) {
    $databasePort = if ($env:DB_PORT) { $env:DB_PORT } else { '5432' }
    $env:DB_URL = "jdbc:postgresql://127.0.0.1:${databasePort}/dissertation_conclusions"
}
$env:SPRING_PROFILES_ACTIVE = 'postgres'
& "$PSScriptRoot/mvnw.cmd" spring-boot:run
exit $LASTEXITCODE
