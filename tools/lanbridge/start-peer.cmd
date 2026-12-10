@echo off
rem 中转站电脑端启动脚本：计划任务指向这里，改参数只改这一处
setlocal
set "PY="
where pythonw.exe >nul 2>nul && set "PY=pythonw.exe"
if not defined PY set "PY=python.exe"
start "" "%PY%" "%~dp0app.py" --port 8081 --token 1234 --minimized --watch "%USERPROFILE%\Desktop\发送到手机"
endlocal
