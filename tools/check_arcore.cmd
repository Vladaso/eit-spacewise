@echo off
rem Prints the connected phone's model/Android version and whether Google Play Services for AR is installed.
setlocal
set "ADB=adb"
for %%d in ("%LOCALAPPDATA%\Android\Sdk" "%ANDROID_SDK_ROOT%" "%ANDROID_HOME%") do if exist "%%~d\platform-tools\adb.exe" set "ADB=%%~d\platform-tools\adb.exe"
echo === adb devices ===
"%ADB%" devices -l
echo.
echo === device ===
"%ADB%" shell getprop ro.product.model
"%ADB%" shell getprop ro.product.brand
"%ADB%" shell getprop ro.build.version.release
"%ADB%" shell getprop ro.build.version.sdk
echo.
echo === ARCore (Google Play Services for AR) ===
"%ADB%" shell pm list packages | findstr ar.core
if errorlevel 1 (
  echo   NOT installed. Open the Play Store on the phone and install "Google Play Services for AR",
  echo   or let the app prompt for it. If the Play Store says the device is not compatible, the phone is
  echo   not ARCore-certified; record that in docs\scoping.md section 4.
) else (
  "%ADB%" shell dumpsys package com.google.ar.core | findstr versionName
)
echo.
echo === depth sensors (informational) ===
"%ADB%" shell dumpsys media.camera 2^>nul | findstr /i "DEPTH tof" | findstr /v /i "REQUEST"
echo (done)
endlocal
pause
