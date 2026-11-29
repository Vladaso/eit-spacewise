@echo off
rem Settings for the demo\*.cmd launchers. Copy this file to demo\config.local.cmd (git-ignored) and edit it:
rem   copy demo\config.example.cmd demo\config.local.cmd
rem The scan server runs inside a WSL2 distro; these values tell the launchers where it lives.

rem WSL distro that runs the server (list them with: wsl -l -v)
set "EIT_WSL_DISTRO=Ubuntu"

rem Linux user inside that distro
set "EIT_WSL_USER=YOUR_LINUX_USER"

rem Runtime folder inside WSL as a Linux path (~ allowed, no spaces). It holds .venv, models, runs and logs;
rem start-server.cmd copies ..\scan into it.
set "EIT_WSL_DIR=~/eit-scan"

rem The same folder as Windows sees it (UNC path), used by the robocopy sync in start-server.cmd
set "EIT_WSL_UNC=\\wsl$\Ubuntu\home\YOUR_LINUX_USER\eit-scan"

rem Port of the server on localhost; must match EITSCAN_PORT in scan\config.local.sh (default 8787)
set "EIT_PORT=8787"
