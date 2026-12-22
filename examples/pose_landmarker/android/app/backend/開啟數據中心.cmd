@echo off
cd /d "%~dp0"
".venv\Scripts\python.exe" open_dashboard.py
if errorlevel 1 pause
