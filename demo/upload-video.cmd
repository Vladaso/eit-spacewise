@echo off
setlocal
rem Fallback when the phone cannot reach the laptop: drag a video file onto this script (or run
rem   upload-video.cmd C:\path\video.mp4 [known_height_cm] ) - it uploads to the local server and opens the result.
if exist "%~dp0config.local.cmd" goto :config
echo demo\config.local.cmd not found. Create it from the template and edit the values:
echo   copy "%~dp0config.example.cmd" "%~dp0config.local.cmd"
pause
exit /b 1
:config
call "%~dp0config.local.cmd"
if "%~1"=="" (
  echo usage: drag a video onto this file, or: upload-video.cmd video.mp4 [known_height_cm]
  pause
  exit /b 1
)
set "V=%~1"
set "KH=%~2"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$a = @('-s','-F',('video=@' + $env:V),'--form-string',('label=' + [IO.Path]::GetFileNameWithoutExtension($env:V))); if ($env:KH) { $a += @('--form-string',('known_height_cm=' + $env:KH)) }; $a += 'http://localhost:%EIT_PORT%/api/scan'; $r = (& curl.exe @a) | ConvertFrom-Json; $r | Format-List; if ($r.job_id) { Start-Process ('http://localhost:%EIT_PORT%/?job=' + $r.job_id) } else { Write-Host 'upload failed - is the server running? (demo\start-server.cmd)' }"
pause
