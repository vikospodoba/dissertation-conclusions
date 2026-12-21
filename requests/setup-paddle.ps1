param([string]$BootstrapPython = 'python')
$ErrorActionPreference = 'Stop'
$projectPath = Split-Path $PSScriptRoot -Parent
$env:UV_CACHE_DIR = Join-Path $projectPath '.local\uv-cache'
$env:UV_PYTHON_INSTALL_DIR = Join-Path $projectPath '.local\python'
$uvPath = Join-Path $projectPath '.local\bootstrap\bin\uv.exe'
if (-not (Test-Path -LiteralPath $uvPath)) {
    & $BootstrapPython -m pip install --target (Join-Path $projectPath '.local\bootstrap') 'uv==0.13.17'
    if ($LASTEXITCODE -ne 0) { throw 'Cannot install uv.' }
}
& $uvPath python install 3.12 --no-bin --no-registry
if ($LASTEXITCODE -ne 0) { throw 'Cannot install local Python 3.12.' }
& $uvPath venv (Join-Path $projectPath '.local\paddle-venv') --python 3.12 --no-project --allow-existing
if ($LASTEXITCODE -ne 0) { throw 'Cannot create local OCR environment.' }
& $uvPath pip install --python (Join-Path $projectPath '.local\paddle-venv\Scripts\python.exe') -r (Join-Path $PSScriptRoot 'paddle-requirements-windows.txt')
if ($LASTEXITCODE -ne 0) { throw 'Cannot install OCR packages.' }
Write-Host 'Installed locally. Start requests/start-paddle.ps1 to download/load the models.'
