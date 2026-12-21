param([string]$PostgresBin='C:\Program Files\PostgreSQL\18\bin')
$ErrorActionPreference='Stop'
$settings=Join-Path $PSScriptRoot '.env.standalone'
if (Test-Path -LiteralPath $settings) {
    foreach ($line in Get-Content -LiteralPath $settings) {
        if ($line -match '^(DB_URL|DB_USER|DB_PASSWORD)=(.*)$' -and -not [Environment]::GetEnvironmentVariable($Matches[1],'Process')) {
            [Environment]::SetEnvironmentVariable($Matches[1],$Matches[2],'Process')
        }
    }
}
if (-not $env:DB_URL -or $env:DB_URL -notmatch '^jdbc:postgresql://(127\.0\.0\.1|localhost):([0-9]+)/([a-z][a-z0-9_]{0,62})$') {
    throw 'Set the local DB_URL as jdbc:postgresql://127.0.0.1:PORT/DATABASE before backup.'
}
$databaseServer=$Matches[1];$databasePort=[int]$Matches[2];$databaseName=$Matches[3]
if (-not $env:DB_USER -or -not $env:DB_PASSWORD) { throw 'DB_USER and DB_PASSWORD are required.' }
$oldPgPassword=$env:PGPASSWORD
try {
    $env:PGPASSWORD=$env:DB_PASSWORD
    & (Join-Path $PSScriptRoot 'requests\backup-local.ps1') -Database $databaseName -Server $databaseServer -Port $databasePort -User $env:DB_USER -PostgresBin $PostgresBin
} finally { $env:PGPASSWORD=$oldPgPassword }
