@echo off
cd /d "%~dp0"
".venv\Scripts\python.exe" -X utf8 run.py %* --open-report
if errorlevel 1 pause
