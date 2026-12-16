@echo off
rem Builds (if needed), installs and launches SpaceWise on the connected phone or emulator (USB debugging on).
rem The ARCore flow is inside the app under ••• → AR measure (beta).
setlocal
cd /d "%~dp0.."
set "ADB=adb"
for %%d in ("%LOCALAPPDATA%\Android\Sdk" "%ANDROID_SDK_ROOT%" "%ANDROID_HOME%") do if exist "%%~d\platform-tools\adb.exe" set "ADB=%%~d\platform-tools\adb.exe"
set APK=app\build\outputs\apk\debug\app-debug.apk

"%ADB%" devices | findstr /r "device$" >nul
if errorlevel 1 (
  echo No phone found. Connect the phone with USB debugging enabled and accept the RSA prompt, or start the emulator.
  "%ADB%" devices
  pause
  exit /b 1
)

if not exist "%APK%" (
  echo APK not found, building...
  call "%CD%\gradlew.bat" assembleDebug
  if errorlevel 1 ( echo Build failed. & pause & exit /b 1 )
)

echo Installing %APK% ...
"%ADB%" install -r "%APK%"
if errorlevel 1 ( echo Install failed. & pause & exit /b 1 )

echo Launching...
"%ADB%" shell am start -n dk.sdu.eit.furnituremeasure/.spacewise.MainActivity
echo Done. Use tools\logcat.cmd to watch the log.
endlocal
pause
