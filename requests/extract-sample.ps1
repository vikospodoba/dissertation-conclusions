param(
    [string]$Directory = (Join-Path $PSScriptRoot '../target/sample'),
    [string]$Endpoint = 'http://127.0.0.1:8080/api/v1/document-extractions',
    [switch]$Download
)
$ErrorActionPreference = 'Stop'
$manifest = Get-Content -Raw -Encoding UTF8 (Join-Path $PSScriptRoot '../docs/mirea-sample.json') | ConvertFrom-Json
New-Item -ItemType Directory -Force $Directory | Out-Null
$arguments = @('--fail-with-body', '--silent', '--show-error', $Endpoint)
foreach ($entry in $manifest) {
    $file = Join-Path $Directory $entry.filename
    if ($Download) { Invoke-WebRequest -UseBasicParsing $entry.url -OutFile $file }
    if (!(Test-Path -LiteralPath $file)) { throw "Файл отсутствует: $file" }
    $arguments += @('-F', "files=@$file", '-F', "kinds=$($entry.kind)")
}
$arguments += @('-o', (Join-Path $Directory 'card.json'))
& (Join-Path $env:SystemRoot 'System32/curl.exe') @arguments
if ($LASTEXITCODE -ne 0) { throw "Ошибка HTTP: curl $LASTEXITCODE" }
Write-Output (Join-Path $Directory 'card.json')
