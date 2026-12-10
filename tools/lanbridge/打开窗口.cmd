@echo off
rem 双击即可：以本项目路径启动窗口版（不依赖当前目录）
chcp 65001 >nul
cd /d "%~dp0"
set "PY="
where pythonw.exe >nul 2>nul && set "PY=pythonw.exe"
if not defined PY set "PY=python.exe"
"%PY%" "%~dp0app.py" --port 8081
if errorlevel 1 pause
