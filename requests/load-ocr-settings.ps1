param([string]$OcrProjectPath = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..')))
$ocrSettingsPath = Join-Path $OcrProjectPath '.env.ocr'
if (Test-Path -LiteralPath $ocrSettingsPath) {
    foreach ($ocrSettingLine in [IO.File]::ReadAllLines($ocrSettingsPath, [Text.Encoding]::UTF8)) {
        if ($ocrSettingLine -match '^(DOCUMENTS_OCR_(?:ENGINE|REMOTE_URL|REMOTE_MODEL|REMOTE_API_KEY|REMOTE_TIMEOUT_SECONDS|REMOTE_MAX_IMAGE_EDGE|REMOTE_MAX_OUTPUT_TOKENS))=(.*)$') {
            if (-not [Environment]::GetEnvironmentVariable($Matches[1], 'Process')) {
                [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2], 'Process')
            }
        }
    }
}
