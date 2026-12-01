@echo off
setlocal
set "PATH=D:\Dev\SDKs\Qt\6.8.3\msvc2022_64\bin;%PATH%"
set "QT_QUICK_CONTROLS_STYLE=Basic"
cd /d "%~dp0build"
start "" "%~dp0build\irisoptic_desktop.exe"
