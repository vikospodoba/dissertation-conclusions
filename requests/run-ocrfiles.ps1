param(
    [Parameter(Mandatory = $true)][string]$Pdf,
    [Parameter(Mandatory = $true)][string]$Model,
    [Parameter(Mandatory = $true)][string]$Java,
    [string]$OcrProject = (Join-Path $env:USERPROFILE 'IdeaProjects/OcrFiles'),
    [string]$OutputDirectory = 'target/sample/ocrfiles',
    [string]$Pages = '1'
)
$ErrorActionPreference = 'Stop'
$source = (Resolve-Path -LiteralPath $Pdf).Path
$project = (Resolve-Path -LiteralPath $OcrProject).Path
$jar = Join-Path $project 'target/ocrfiles-0.0.1-SNAPSHOT.jar'
if (!(Test-Path -LiteralPath $jar)) { throw 'Build OcrFiles with Maven package first' }
New-Item -ItemType Directory -Force $OutputDirectory | Out-Null
$output = (Resolve-Path -LiteralPath $OutputDirectory).Path
$hash = (Get-FileHash -LiteralPath $source -Algorithm SHA256).Hash.ToLowerInvariant()
$started = [DateTime]::UtcNow.ToString('o')
$arguments = @('-jar', $jar, '--spring.main.web-application-type=none', '--ocr.run-on-startup=true',
    "--ocr.input-dir=$(Split-Path -Parent $source)", "--ocr.output-dir=$output",
    "--ocr.filename=$([IO.Path]::GetFileName($source))", "--ocr.model=$Model", "--ocr.pages=$Pages",
    '--ocr.skip-existing=false', '--ocr.max-attempts=2', '--ocr.retry-delay-seconds=1')
$baseName = [IO.Path]::GetFileNameWithoutExtension($source)
$resultPath = Join-Path $output ($baseName + '.json')
$oldTimestamp = if (Test-Path -LiteralPath $resultPath) { (Get-Item -LiteralPath $resultPath).LastWriteTimeUtc } else { [DateTime]::MinValue }
Push-Location $project
try {
    & $Java @arguments > (Join-Path $output ($baseName + '.run.log')) 2>&1
    if ($LASTEXITCODE -ne 0) { throw "OcrFiles process failed: $LASTEXITCODE" }
} finally { Pop-Location }
if (!(Test-Path -LiteralPath $resultPath) -or (Get-Item -LiteralPath $resultPath).LastWriteTimeUtc -le $oldTimestamp) {
    throw 'OcrFiles did not produce a new result'
}
if ((Get-FileHash -LiteralPath $source -Algorithm SHA256).Hash.ToLowerInvariant() -ne $hash) { throw 'Original PDF changed during OCR' }
$result = Get-Content -Raw -Encoding UTF8 -LiteralPath $resultPath | ConvertFrom-Json
if ($result.filename -ne [IO.Path]::GetFileName($source) -or !$result.pages) { throw 'Invalid OcrFiles result' }
$result | Add-Member -NotePropertyName sourceSha256 -NotePropertyValue $hash -Force
$utf8 = New-Object Text.UTF8Encoding($false)
[IO.File]::WriteAllText($resultPath, ($result | ConvertTo-Json -Depth 30), $utf8)
$metadata = @{sourceSha256=$hash; model=$Model; pages=$Pages; startedUtc=$started; completedUtc=[DateTime]::UtcNow.ToString('o');
    engine='OcrFiles'; jarSha256=(Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash.ToLowerInvariant();
    failedPages=@($result.pages | Where-Object {$_.text -match '<!-- OCR failed'} | ForEach-Object {$_.pageNumber})}
[IO.File]::WriteAllText((Join-Path $output ($baseName + '.provenance.json')), ($metadata | ConvertTo-Json -Depth 5), $utf8)
if ($metadata.failedPages.Count -gt 0) { throw "OCR failed on pages: $($metadata.failedPages -join ','); see saved JSON" }
Write-Output $resultPath
