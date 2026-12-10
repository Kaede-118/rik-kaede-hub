@echo off
rem 中转站电脑端启动脚本：计划任务/开机自启都指向这里，改参数只改这一处
rem 不设 --token 时不做校验，手机端「电脑」弹窗里的 token 留空即可
setlocal
set "PY="
where pythonw.exe >nul 2>nul && set "PY=pythonw.exe"
if not defined PY set "PY=python.exe"
start "" "%PY%" "%~dp0app.py" --port 8081 --minimized
endlocal
