@echo off
cd /d "%~dp0"
".venv\Scripts\python.exe" -X utf8 run.py %* --ask-rule --open-report
if errorlevel 1 pause
