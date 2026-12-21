param(
    [Parameter(Mandatory = $true)][string]$Pdf,
    [Parameter(Mandatory = $true)][string]$OcrJson,
    [Parameter(Mandatory = $true)][string]$Kind,
    [string]$Output = 'target/ocrfiles-card.json',
    [string]$Endpoint = 'http://127.0.0.1:8080/api/v1/document-extractions/ocrfiles'
)
$ErrorActionPreference = 'Stop'
foreach ($file in @($Pdf, $OcrJson)) {
    if (!(Test-Path -LiteralPath $file -PathType Leaf)) { throw "Файл отсутствует: $file" }
}
& (Join-Path $env:SystemRoot 'System32/curl.exe') --fail-with-body --silent --show-error $Endpoint `
    -F "file=@$Pdf;type=application/pdf" -F "ocr=@$OcrJson;type=application/json" `
    --form-string "kind=$Kind" -o $Output
if ($LASTEXITCODE -ne 0) { throw "Ошибка импорта OcrFiles: curl $LASTEXITCODE; ответ сохранён в $Output" }
Write-Output $Output
