@echo off
rem Copies the saved scans (index.json, photos, PLY clouds) from the phone to validation\pulled\ on the PC.
setlocal
cd /d "%~dp0.."
set "ADB=adb"
for %%d in ("%LOCALAPPDATA%\Android\Sdk" "%ANDROID_SDK_ROOT%" "%ANDROID_HOME%") do if exist "%%~d\platform-tools\adb.exe" set "ADB=%%~d\platform-tools\adb.exe"
set PKG=dk.sdu.eit.furnituremeasure
if not exist validation\pulled mkdir validation\pulled
rem exec-out instead of shell: no terminal, so JPEG bytes and file names arrive without CR/LF rewriting.
"%ADB%" exec-out run-as %PKG% ls files/scans
for /f "usebackq delims=" %%f in (`"%ADB%" exec-out run-as %PKG% ls files/scans`) do (
  "%ADB%" exec-out run-as %PKG% cat files/scans/%%f > validation\pulled\%%f
  echo pulled %%f
)
echo Files are in validation\pulled\ . Analyse a cloud with:
echo   python tools\analyze_cloud.py validation\pulled\^<id^>.ply --plot validation\pulled\^<id^>.png
endlocal
pause
