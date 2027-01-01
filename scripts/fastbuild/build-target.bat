@echo off
chcp 65001 >nul
rem MapSyncer fastbuild (Python 3.11+)
setlocal EnableExtensions EnableDelayedExpansion

for %%I in ("%~dp0..\..") do set "PROJECT_ROOT=%%~sI"
set "SCRIPT_DIR=%~dp0"
if not defined GRADLE_USER_HOME set "GRADLE_USER_HOME=%USERPROFILE%\.gradle"

rem Gradle 8.9 cannot accept the CJK project path as java.io.tmpdir.
rem Use the already-resolved 8.3 short path and make sure the directory exists.
set "BUILD_TEMP=%PROJECT_ROOT%\cache\tmp\client-command-matrix\build-temp"
if not exist "%BUILD_TEMP%" mkdir "%BUILD_TEMP%" >nul 2>&1
if not exist "%BUILD_TEMP%" (
    echo [ERROR] Unable to create build temp directory: %BUILD_TEMP%
    exit /b 1
)
set "TEMP=%BUILD_TEMP%"
set "TMP=%BUILD_TEMP%"
set "TMPDIR=%BUILD_TEMP%"

if "%~1"=="" goto :usage
set "TARGET=%~1"
shift

:parse_flags
if "%~1"=="" goto :dispatch
if /i "%~1"=="-Offline" (
    set "GRADLE_OFFLINE=--offline"
    shift
    goto :parse_flags
)
if /i "%~1"=="-Clean" (
    set "CLEAN=1"
    shift
    goto :parse_flags
)
if /i "%~1"=="-NoTest" (
    set "NOTEST=1"
    shift
    goto :parse_flags
)
echo [ERROR] Unknown option: %~1
goto :usage

:dispatch
if /i "%TARGET%"=="regression" (
    call "%SCRIPT_DIR%build-regression.bat"
    exit /b !errorlevel!
)
if /i "%TARGET%"=="packager" (
    call "%SCRIPT_DIR%build-packager.bat"
    exit /b !errorlevel!
)
cd /d "%PROJECT_ROOT%"
if /i "%TARGET%"=="core" goto :lib
if /i "%TARGET%"=="platform-api" goto :lib
python "%SCRIPT_DIR%build.py" "%TARGET%"
exit /b %errorlevel%

:lib
call gradlew.bat -PmapsyncerTargets=libs :libs:%TARGET%:build %GRADLE_OFFLINE%
exit /b %errorlevel%

:usage
echo Usage: build-target.bat ^<target^> [-Offline] [-Clean] [-NoTest]
exit /b 1
