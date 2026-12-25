@echo off
setlocal
cd /d "%~dp0..\.."

set SETTINGS_BAK=settings.bak.gradle
set SETTINGS_FILE=settings.gradle
set SETTINGS_PAPER=scripts\fastbuild\settings-paper.gradle

echo ============================================
echo   Building: Paper 26.3 (isolated settings)
echo ============================================

if exist "%SETTINGS_BAK%" del "%SETTINGS_BAK%"
ren "%SETTINGS_FILE%" "%SETTINGS_BAK%"
copy "%SETTINGS_PAPER%" "%SETTINGS_FILE%" >nul

call gradlew.bat :mc-26.3:paper:clean :mc-26.3:paper:build -x test
set RESULT=%errorlevel%

if exist "%SETTINGS_FILE%" del "%SETTINGS_FILE%"
ren "%SETTINGS_BAK%" "%SETTINGS_FILE%"

if %RESULT% neq 0 (
    echo Build failed!
    exit /b 1
)

echo.
echo Output: mc-26.3\paper\build\libs\
dir /b mc-26.3\paper\build\libs\*.jar
