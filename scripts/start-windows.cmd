@echo off
rem Windows: starts the whole stack in Docker Desktop. Arguments pass through: -Stop, -Reset, -FrontendDir <path>.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0start-windows.ps1" %*
if errorlevel 1 pause
