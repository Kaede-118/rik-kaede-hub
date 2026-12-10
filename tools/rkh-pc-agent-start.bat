@echo off
setlocal

rem -- RKH PC agent launcher (keep this file ASCII-only) --
rem Autostart : put a SHORTCUT to rkh-pc-agent-start.vbs into shell:startup
rem Phone URL : http://<this-pc-lan-ip>:8765
rem Token     : the TOKEN value below (must match the phone side)
rem Scope     : edit ROOT to expose a narrower directory
rem Readonly  : set EXTRA=--readonly to block write and run
rem Log       : %LOCALAPPDATA%\rkh-pc-agent.log (when started via the .vbs)

pushd "%~dp0.."
set "ROOT=%CD%"
popd

set "PORT=8765"
set "TOKEN=rkhpc-k6hdzqHNsGkbaaAZ"
set "EXTRA="

"C:\Python313\python.exe" "%~dp0rkh-pc-agent.py" --root "%ROOT%" --port %PORT% --token "%TOKEN%" %EXTRA%
