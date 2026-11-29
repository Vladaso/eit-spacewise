@echo off
setlocal
rem Health of the scan server: scripts/status.sh inside WSL (health JSON, GPU, RAM, log lines, phone route check).
if exist "%~dp0config.local.cmd" goto :config
echo demo\config.local.cmd not found. Create it from the template and edit the values:
echo   copy "%~dp0config.example.cmd" "%~dp0config.local.cmd"
pause
exit /b 1
:config
call "%~dp0config.local.cmd"
wsl -d %EIT_WSL_DISTRO% -u %EIT_WSL_USER% -- bash -lc "cd %EIT_WSL_DIR% && scripts/status.sh"
pause
