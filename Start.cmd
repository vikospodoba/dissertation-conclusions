@echo off
powershell.exe -NoProfile -File "%~dp0Start.ps1" -InitializeDatabase
if errorlevel 1 pause
