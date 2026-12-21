param(
    [string]$Manifest = (Join-Path $PSScriptRoot '../docs/council-corpus.json'),
    [ValidateRange(1,5)][int]$Cases = 3,
    [string]$OutputDirectory = 'target/sample/council'
)
$ErrorActionPreference = 'Stop'
$corpus = Get-Content -LiteralPath $Manifest -Raw -Encoding UTF8 | ConvertFrom-Json
New-Item -ItemType Directory -Force -Path $OutputDirectory | Out-Null
$provenance = @()
$index = 0
foreach ($case in @($corpus.cases | Where-Object { $_.split -eq 'DEVELOPMENT' } | Select-Object -First $Cases)) {
    $index++
    foreach ($document in $case.documents) {
        if ($document.purpose -ne 'REFERENCE_ONLY' -and $document.label -ne 'Автореферат') { continue }
        $uri = [Uri]$document.url
        if ($uri.Scheme -ne 'https' -or $uri.Host -ne 'www.mirea.ru') { throw 'Expected an HTTPS URL on www.mirea.ru' }
        $suffix = if ($document.purpose -eq 'REFERENCE_ONLY') { 'conclusion' } else { 'abstract' }
        $path = Join-Path $OutputDirectory ('case-{0:d2}-{1}.pdf' -f $index,$suffix)
        if (!(Test-Path -LiteralPath $path)) {
            $temporary = $path + '.download'
            try {
                Invoke-WebRequest -Uri $uri.AbsoluteUri -OutFile $temporary
                $bytes = [IO.File]::ReadAllBytes([IO.Path]::GetFullPath($temporary))
                if ($bytes.Length -lt 5 -or [Text.Encoding]::ASCII.GetString($bytes,0,5) -ne '%PDF-') { throw 'Response is not PDF' }
                Move-Item -LiteralPath $temporary -Destination $path
            } finally { Remove-Item -LiteralPath $temporary -ErrorAction SilentlyContinue }
        }
        $provenance += [ordered]@{case=$case.id;purpose=$document.purpose;filename=[IO.Path]::GetFileName($path);
            url=$uri.AbsoluteUri;sha256=(Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant()}
    }
}
$provenance | ConvertTo-Json -Depth 10 | Set-Content -LiteralPath (Join-Path $OutputDirectory 'download-provenance.json') -Encoding UTF8
Write-Output 'Downloaded development references and abstracts. HOLDOUT materials were not fetched.'
