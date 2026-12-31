@echo off
setlocal
cd /d "D:\historicalnationscore" || exit /b 1
if not exist "build\rtp-tmp" mkdir "build\rtp-tmp"
set "TEMP=%CD%\build\rtp-tmp"
set "TMP=%TEMP%"
"C:\Program Files\Java\jdk-17\bin\java.exe" "-Djava.io.tmpdir=%TEMP%" "tools\InstallRtp.java" 22256BFCB62C1CDEE8AF42056C504319A82C7FD44371BA7471B57F8B8FEE9CA0
set "RESULT=%ERRORLEVEL%"
pause
exit /b %RESULT%
