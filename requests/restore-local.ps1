param(
    [Parameter(Mandatory = $true)][string]$BackupPath,
    [Parameter(Mandatory = $true)][string]$NewDatabase,
    [string]$Server = '127.0.0.1',
    [int]$Port = 5433,
    [string]$User = 'dissertation_test'
)
$ErrorActionPreference = 'Stop'
$postgresBin = 'C:\Program Files\PostgreSQL\18\bin'
if ($NewDatabase -notmatch '^[a-z][a-z0-9_]{0,62}$' -or $NewDatabase -in @('postgres', 'template0', 'template1', 'dissertation_conclusions_demo')) {
    throw 'Choose a new isolated database name; the working database cannot be overwritten.'
}
$archivePath = (Resolve-Path -LiteralPath $BackupPath).Path
& (Join-Path $postgresBin 'pg_restore.exe') --list $archivePath | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'Invalid backup archive.' }
# createdb fails when the target already exists. No DROP, --clean or overwrite is used.
& (Join-Path $postgresBin 'createdb.exe') --host=$Server --port=$Port --username=$User --template=template0 $NewDatabase
if ($LASTEXITCODE -ne 0) { throw 'Could not create a new database. No existing database was changed.' }
& (Join-Path $postgresBin 'pg_restore.exe') --host=$Server --port=$Port --username=$User --dbname=$NewDatabase --no-owner --no-acl --exit-on-error $archivePath
if ($LASTEXITCODE -ne 0) { throw "Restore failed in the new database $NewDatabase. The original database is unchanged." }
Write-Output "Restored into $NewDatabase. Inspect it before changing DB_URL."
