@echo off
setlocal
cd /d "%~dp0..\.."
set "TARGET=%~1"
if not defined TARGET set "TARGET=all"
if defined JAVA_HOME_25_X64 set "JAVA_HOME=%JAVA_HOME_25_X64%"
call gradlew.bat "-PmapsyncerPaper=%TARGET%" --project-cache-dir cache/gradle-paper collectPaper -x test %GRADLE_OFFLINE%
exit /b %errorlevel%
