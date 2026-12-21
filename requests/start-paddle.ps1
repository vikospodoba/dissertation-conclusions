$ErrorActionPreference = 'Stop'
$projectPath = Split-Path $PSScriptRoot -Parent
$pythonPath = Join-Path $projectPath '.local\paddle-venv\Scripts\python.exe'
if (-not (Test-Path -LiteralPath $pythonPath)) { throw 'Run requests/setup-paddle.ps1 first.' }
$env:PYTHONUTF8 = '1'
$env:PADDLE_PDX_CACHE_HOME = Join-Path $projectPath '.local\paddlex'
$env:HF_HOME = Join-Path $projectPath '.local\huggingface'
$env:MODELSCOPE_CACHE = Join-Path $projectPath '.local\modelscope'
$env:PADDLE_HOME = Join-Path $projectPath '.local\paddle-home'
$env:PADDLE_PDX_DISABLE_MODEL_SOURCE_CHECK = 'True'
$env:OMP_NUM_THREADS = '1'
# The legacy dataset module hardcodes ~/.cache/paddle. Give only the child
# process a private profile directory; do not change the Windows user profile.
$workerProfilePath = Join-Path $projectPath '.local\worker-profile'
New-Item -ItemType Directory -Path $workerProfilePath -Force | Out-Null
$workerStart = [Diagnostics.ProcessStartInfo]::new($pythonPath)
$workerStart.UseShellExecute = $false
$workerStart.CreateNoWindow = $true
$workerStart.ArgumentList.Add((Join-Path $PSScriptRoot 'paddle_worker.py'))
$workerStart.ArgumentList.Add('--cache')
$workerStart.ArgumentList.Add((Join-Path $projectPath '.local\paddle-results'))
$workerStart.Environment['USERPROFILE'] = $workerProfilePath
$workerProcess = [Diagnostics.Process]::Start($workerStart)
try {
    $workerProcess.WaitForExit()
    if ($workerProcess.ExitCode -ne 0) { throw "PaddleOCR stopped with exit code $($workerProcess.ExitCode)" }
} finally {
    if (-not $workerProcess.HasExited) { $workerProcess.Kill($true) }
    $workerProcess.Dispose()
}
