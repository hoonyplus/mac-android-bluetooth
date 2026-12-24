@echo off
chcp 65001 >nul
setlocal
title S7 LineageOS Windows Helper
set "SCRIPT=%~dp0setup-s7-lineage.ps1"
if not exist "%SCRIPT%" (
  echo [ERROR] setup-s7-lineage.ps1 not found next to run.bat.
  pause
  exit /b 1
)
where powershell.exe >nul 2>&1
if errorlevel 1 (
  echo [ERROR] Windows PowerShell was not found on this PC.
  pause
  exit /b 1
)
powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%SCRIPT%" %*
set "RC=%ERRORLEVEL%"
echo.
echo [run.bat] PowerShell exited with code %RC%.
pause
exit /b %RC%
