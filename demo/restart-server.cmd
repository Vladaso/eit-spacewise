@echo off
setlocal
rem Stop + start the scan server (use when the UI says "loading model..." for over a minute or a job hangs).
if exist "%~dp0config.local.cmd" goto :config
echo demo\config.local.cmd not found. Create it from the template and edit the values:
echo   copy "%~dp0config.example.cmd" "%~dp0config.local.cmd"
pause
exit /b 1
:config
call "%~dp0config.local.cmd"
wsl -d %EIT_WSL_DISTRO% -u %EIT_WSL_USER% -- bash -lc "cd %EIT_WSL_DIR% && scripts/stop.sh; sleep 2; scripts/start.sh"
if not "%EIT_NO_BROWSER%"=="1" start "" http://localhost:%EIT_PORT%
pause
