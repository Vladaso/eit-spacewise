@echo off
setlocal
rem EiT furniture scan - start the GPU server and open the UI.
rem The server runs inside WSL because CUDA/torch wheels are Linux-only and the WSL distro may not see C:.
rem The code's source of truth is ..\scan ; it is synced into the WSL runtime folder first
rem (runtime-only dirs .venv, models, runs, logs are never touched). Settings: demo\config.local.cmd
if exist "%~dp0config.local.cmd" goto :config
echo demo\config.local.cmd not found. Create it from the template and edit the values:
echo   copy "%~dp0config.example.cmd" "%~dp0config.local.cmd"
pause
exit /b 1
:config
call "%~dp0config.local.cmd"
for %%I in ("%~dp0..") do set "ROOT=%%~fI"
echo [1/3] syncing "%ROOT%\scan" to the WSL runtime folder ...
robocopy "%ROOT%\scan" "%EIT_WSL_UNC%" /E /XD .venv models runs logs tmp third_party .git fallback __pycache__ /XF *.pyc /NJH /NJS /NFL /NDL /NP
if errorlevel 8 (
  echo robocopy FAILED - is WSL running?  Try: wsl -d %EIT_WSL_DISTRO% -u %EIT_WSL_USER% -- echo ok
  pause
  exit /b 1
)
echo [2/3] starting the server (first start loads the model, ~20 s) ...
wsl -d %EIT_WSL_DISTRO% -u %EIT_WSL_USER% -- bash -lc "cd %EIT_WSL_DIR% && scripts/start.sh"
if errorlevel 1 (
  echo server did not come up - see docs\demo-script.md "If something breaks", or run demo\status.cmd
  pause
  exit /b 1
)
echo [3/3] opening http://localhost:%EIT_PORT%
echo       phone: see "Show QR for phone" in the UI / scan\config.local.sh
if not "%EIT_NO_BROWSER%"=="1" start "" http://localhost:%EIT_PORT%
pause
