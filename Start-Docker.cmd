@echo off
setlocal
pushd "%~dp0"
where docker >nul 2>nul
if errorlevel 1 (
  echo Install and start Docker Desktop with Linux containers first.
  goto failed
)
if not exist ".env.docker" (
  powershell.exe -NoProfile -Command "$ErrorActionPreference='Stop'; $bytes=New-Object byte[] 32; $rng=[Security.Cryptography.RandomNumberGenerator]::Create(); try {$rng.GetBytes($bytes)} finally {$rng.Dispose()}; $password=[Convert]::ToBase64String($bytes); $config=[IO.File]::ReadAllText('docker.env.example') -replace '(?m)^DB_PASSWORD=\s*$',('DB_PASSWORD='+$password); [IO.File]::WriteAllText('.env.docker',$config,[Text.UTF8Encoding]::new($false))"
  if errorlevel 1 goto failed
)
for /f "usebackq tokens=1,* delims==" %%A in (".env.docker") do (
  if "%%A"=="APP_PORT" if not defined APP_PORT set "APP_PORT=%%B"
  if "%%A"=="SYNTHESIS_ENABLED" if not defined SYNTHESIS_ENABLED set "SYNTHESIS_ENABLED=%%B"
  if "%%A"=="SYNTHESIS_MODEL" if not defined SYNTHESIS_MODEL set "SYNTHESIS_MODEL=%%B"
)
if not defined APP_PORT set "APP_PORT=8080"
if not defined SYNTHESIS_MODEL set "SYNTHESIS_MODEL=qwen3:8b"
if /i "%~1"=="--generation" (
  powershell.exe -NoProfile -Command "$ErrorActionPreference='Stop'; $path='.env.docker'; $config=[IO.File]::ReadAllText($path) -replace '(?m)^SYNTHESIS_ENABLED=.*$','SYNTHESIS_ENABLED=true'; [IO.File]::WriteAllText($path,$config,[Text.UTF8Encoding]::new($false))"
  if errorlevel 1 goto failed
  set "SYNTHESIS_ENABLED=true"
)
set "GENERATION_PROFILE="
if /i "%SYNTHESIS_ENABLED%"=="true" set "GENERATION_PROFILE=--profile generation"
docker compose --env-file .env.docker -f compose.docker.yaml %GENERATION_PROFILE% up -d --wait --wait-timeout 240 app
if errorlevel 1 goto failed
if /i "%SYNTHESIS_ENABLED%"=="true" (
  docker compose --env-file .env.docker -f compose.docker.yaml --profile generation up -d --force-recreate --wait --wait-timeout 180 ollama
  if errorlevel 1 goto failed
)
if /i "%~1"=="--generation" (
  docker compose --env-file .env.docker -f compose.docker.yaml --profile generation exec -T ollama ollama pull "%SYNTHESIS_MODEL%"
  if errorlevel 1 goto failed
)
echo Open http://localhost:%APP_PORT%/
echo PostgreSQL data is preserved between launches.
popd
exit /b 0
:failed
echo Startup failed. Check the message above. No existing data was deleted.
pause
popd
exit /b 1
