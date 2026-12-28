@echo off
rem SafeDriveCarSender deploy (double-click or: deploy.bat -Release)
chcp 65001 >nul
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0deploy.ps1" %*
pause
