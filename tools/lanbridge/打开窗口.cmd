@echo off
rem 双击即可：起托盘并打开界面（不依赖当前目录）
chcp 65001 >nul
cd /d "%~dp0"
set "PY="
where pythonw.exe >nul 2>nul && set "PY=pythonw.exe"
if not defined PY set "PY=python.exe"
start "" "%PY%" "%~dp0app.py" --port 8081 --open
