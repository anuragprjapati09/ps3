@echo off
cd /d "%~dp0"
python receiver.py --mode auto
if errorlevel 1 pause
