@echo off
rem Filtered logcat: our tag, ARCore and crashes. Ctrl+C to stop.
setlocal
set "ADB=adb"
for %%d in ("%LOCALAPPDATA%\Android\Sdk" "%ANDROID_SDK_ROOT%" "%ANDROID_HOME%") do if exist "%%~d\platform-tools\adb.exe" set "ADB=%%~d\platform-tools\adb.exe"
"%ADB%" logcat -c
"%ADB%" logcat FurniScan:V ARCore:I AndroidRuntime:E *:S
endlocal
