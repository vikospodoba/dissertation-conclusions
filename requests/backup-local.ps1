param(
    [string]$Database = 'dissertation_conclusions_demo',
    [string]$Server = '127.0.0.1',
    [int]$Port = 5433,
    [string]$User = 'dissertation_test',
    [string]$OutputDirectory = (Join-Path $PSScriptRoot '..\.local\backups'),
    [string]$PostgresBin = 'C:\Program Files\PostgreSQL\18\bin'
)
$ErrorActionPreference = 'Stop'
if ($Database -notmatch '^[a-z][a-z0-9_]{0,62}$') { throw 'Invalid database name.' }
$backupDirectory = [IO.Path]::GetFullPath($OutputDirectory)
New-Item -ItemType Directory -Path $backupDirectory -Force | Out-Null
$backupPath = Join-Path $backupDirectory ($Database + '-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '-' + [guid]::NewGuid().ToString('N').Substring(0, 8) + '.dump')
& (Join-Path $postgresBin 'pg_dump.exe') --host=$Server --port=$Port --username=$User --dbname=$Database --format=custom --no-owner --no-acl --file=$backupPath
if ($LASTEXITCODE -ne 0) { throw 'Backup failed. Existing backups are unchanged.' }
& (Join-Path $postgresBin 'pg_restore.exe') --list $backupPath | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'The backup archive could not be verified.' }
Write-Output $backupPath
