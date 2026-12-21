param(
    [Parameter(Mandatory = $true)][string]$Manifest,
    [string]$Output = 'target/bundle-card.json',
    [string]$Endpoint = 'http://127.0.0.1:8080/api/v1/document-extractions/bundle'
)
$ErrorActionPreference = 'Stop'
$manifestFile = (Resolve-Path -LiteralPath $Manifest).Path
$baseDirectory = Split-Path -Parent $manifestFile
$config = Get-Content -Raw -Encoding UTF8 -LiteralPath $manifestFile | ConvertFrom-Json
if (!$config.documents -or @($config.documents).Count -gt 40) { throw 'Нужно от 1 до 40 документов' }
$arguments = @('--fail-with-body', '--silent', '--show-error', $Endpoint)
$entries = @()
$index = 0
$fileIndexes = @{}
foreach ($document in $config.documents) {
    if (!$document.pdf -or !$document.kind) { throw 'Укажите pdf и kind каждого документа' }
    $pdf = if ([IO.Path]::IsPathRooted($document.pdf)) { [IO.Path]::GetFullPath($document.pdf) }
           else { [IO.Path]::GetFullPath((Join-Path $baseDirectory $document.pdf)) }
    if (!(Test-Path -LiteralPath $pdf -PathType Leaf)) { throw "PDF отсутствует: $pdf" }
    if (!$fileIndexes.ContainsKey($pdf)) {
        $fileIndexes[$pdf] = $index
        $arguments += @('-F', "files=@$pdf;type=application/pdf")
        $index++
    }
    $entry = [ordered]@{fileIndex = $fileIndexes[$pdf]; kind = $document.kind}
    if ($null -ne $document.fromPage) { $entry.fromPage = $document.fromPage }
    if ($null -ne $document.toPage) { $entry.toPage = $document.toPage }
    if ($document.ocrJson) {
        $json = if ([IO.Path]::IsPathRooted($document.ocrJson)) { [IO.Path]::GetFullPath($document.ocrJson) }
                else { [IO.Path]::GetFullPath((Join-Path $baseDirectory $document.ocrJson)) }
        $entry.ocr = Get-Content -Raw -Encoding UTF8 -LiteralPath $json | ConvertFrom-Json
    }
    $entries += $entry
}
$temporaryManifest = [IO.Path]::GetTempFileName()
try {
    $payload = @{documents = $entries} | ConvertTo-Json -Depth 30
    [IO.File]::WriteAllText($temporaryManifest, $payload, (New-Object Text.UTF8Encoding($false)))
    $arguments += @('-F', "manifest=@$temporaryManifest;type=application/json", '-o', $Output)
    & (Join-Path $env:SystemRoot 'System32/curl.exe') @arguments
    if ($LASTEXITCODE -ne 0) { throw "Ошибка загрузки комплекта: curl $LASTEXITCODE; ответ сохранён в $Output" }
    Write-Output $Output
} finally {
    Remove-Item -LiteralPath $temporaryManifest -Force -ErrorAction SilentlyContinue
}
