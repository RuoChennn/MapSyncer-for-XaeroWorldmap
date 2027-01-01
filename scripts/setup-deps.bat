@echo off
chcp 65001 >nul
rem JDK and Gradle setup. Use -Quick to skip matrix prefetch.
setlocal EnableExtensions EnableDelayedExpansion

for %%I in ("%~dp0..") do set "PROJECT_ROOT=%%~sI"
cd /d "%PROJECT_ROOT%"

set "GRADLE_WRAPPER=%PROJECT_ROOT%\gradlew.bat"
set "GRADLE89_DIR=%PROJECT_ROOT%\gradle-8.9"
set "GRADLE89_BIN=%GRADLE89_DIR%\bin\gradle.bat"
set "CACHE_DIR=%PROJECT_ROOT%\cache\tmp\setup-deps"
set "GRADLE89_ZIP=%CACHE_DIR%\gradle-8.9-bin.zip"
set "GRADLE89_URL=https://services.gradle.org/distributions/gradle-8.9-bin.zip"

set "QUICK=0"
set "SKIPJDK=0"
set "SKIPGRADLE89=0"
set "SKIPMAVEN=0"
set "NOPAUSE=0"

:parse_args
if "%~1"=="" goto :after_args
if /i "%~1"=="-Quick" set "QUICK=1"
if /i "%~1"=="-SkipJdk" set "SKIPJDK=1"
if /i "%~1"=="-SkipGradle89" set "SKIPGRADLE89=1"
if /i "%~1"=="-SkipMaven" set "SKIPMAVEN=1"
if /i "%~1"=="-NoPause" set "NOPAUSE=1"
shift
goto :parse_args

:after_args
echo ============================================
echo  MapSyncer - Setup Development Dependencies
echo ============================================
echo Project: %PROJECT_ROOT%

call :detect_jdks
call :ensure_jdks


echo.
echo ==^> Gradle Wrapper (via gradlew)
call :apply_jdk25
call "%GRADLE_WRAPPER%" --version
if errorlevel 1 (
    echo     [FAIL] gradlew.bat --version failed
    goto :fail
)
echo     [OK] Gradle Wrapper ready

if "%SKIPGRADLE89%"=="1" (
    echo     [WARN] SkipGradle89 set
) else (
    call :ensure_gradle89
    if errorlevel 1 goto :fail
)

if "%QUICK%"=="1" (
    echo     [WARN] Quick mode: skipped Maven / MC artifact prefetch
    goto :done
)
if "%SKIPMAVEN%"=="1" (
    echo     [WARN] SkipMaven set
    goto :done
)

rem Forward the detected installations to build.py before it selects the Forge launcher.
for %%M in (17 21 25) do if defined JDK%%M set "JAVA_HOME_%%M_X64=!JDK%%M!"
set "EXTRA="
if "%SKIPGRADLE89%"=="1" set "EXTRA=--skip-forge"
python scripts\fastbuild\build.py all --prefetch %EXTRA%
if errorlevel 1 goto :fail

:done
echo.
echo ============================================
echo  Setup complete
echo ============================================
echo.
echo Next steps:
echo   cmd /c scripts\fastbuild\build-all.bat
echo   cmd /c scripts\fastbuild\build-target.bat fabric-1.21.1
echo.
if "%NOPAUSE%"=="0" pause
exit /b 0

:fail
echo.
echo [ERROR] setup-deps failed
if "%NOPAUSE%"=="0" pause
exit /b 1

rem ------------------------------------------------------------
rem JDK 检测：扫描常见 Temurin 安装目录，记录 17/21/25 的完整路径
rem ------------------------------------------------------------
:detect_jdks
set "JDK17="
set "JDK21="
set "JDK25="
for %%M in (17 21 25) do (
    if defined JAVA_HOME_%%M if exist "!JAVA_HOME_%%M!\bin\java.exe" set "JDK%%M=!JAVA_HOME_%%M!"
    if defined JAVA_HOME_%%M_X64 if exist "!JAVA_HOME_%%M_X64!\bin\java.exe" set "JDK%%M=!JAVA_HOME_%%M_X64!"
)
for %%R in (
    "%ProgramFiles%\Eclipse Adoptium"
    "%ProgramFiles%\Java"
    "%ProgramFiles(x86)%\Eclipse Adoptium"
) do (
    if exist "%%~R" (
        for /d %%D in ("%%~R\jdk-*") do (
            if exist "%%~D\bin\java.exe" (
                set "JDK_NAME=%%~nxD"
                set "JDK_MAJOR="
                for /f "tokens=2 delims=-" %%A in ("!JDK_NAME!") do (
                    for /f "tokens=1 delims=." %%B in ("%%A") do set "JDK_MAJOR=%%B"
                )
                if "!JDK_MAJOR!"=="17" if not defined JDK17 set "JDK17=%%~fD"
                if "!JDK_MAJOR!"=="21" if not defined JDK21 set "JDK21=%%~fD"
                if "!JDK_MAJOR!"=="25" if not defined JDK25 set "JDK25=%%~fD"
            )
        )
    )
)
exit /b 0

:ensure_jdks
echo.
echo ==^> JDK 17 / 21 / 25 (Eclipse Temurin)
where winget >nul 2>&1
if errorlevel 1 echo     [WARN] winget not found; only detect existing JDKs

for %%M in (17 21 25) do call :ensure_one_jdk %%M

call :detect_jdks
for %%M in (17 21 25) do call :report_one_jdk %%M
exit /b 0

:ensure_one_jdk
set "M=%~1"
set "JDKVAL="
if "%M%"=="17" set "JDKVAL=%JDK17%"
if "%M%"=="21" set "JDKVAL=%JDK21%"
if "%M%"=="25" set "JDKVAL=%JDK25%"
if defined JDKVAL (
    echo     [OK] JDK %M% -^> !JDKVAL!
    exit /b 0
)
if "%SKIPJDK%"=="1" (
    echo     [WARN] JDK %M% missing ^(SkipJdk set^)
    exit /b 0
)
where winget >nul 2>&1
if errorlevel 1 (
    echo     [WARN] JDK %M% missing; install Temurin %M% manually
    exit /b 0
)
echo     Installing Temurin JDK %M% via winget...
winget install --id EclipseAdoptium.Temurin.%M%.JDK --accept-package-agreements --accept-source-agreements --disable-interactivity --silent
if errorlevel 1 echo     [WARN] winget install JDK %M% failed
call :detect_jdks
exit /b 0

:report_one_jdk
set "M=%~1"
set "JDKVAL="
if "%M%"=="17" set "JDKVAL=%JDK17%"
if "%M%"=="21" set "JDKVAL=%JDK21%"
if "%M%"=="25" set "JDKVAL=%JDK25%"
if defined JDKVAL (
    echo     [OK] JDK %M% ready
) else (
    echo     [FAIL] JDK %M% still missing
)
exit /b 0

rem ------------------------------------------------------------
rem Select the launcher JDK without modifying repository properties.
:apply_jdk25
if defined JDK25 (
    set "JAVA_HOME=!JDK25!"
    set "PATH=!JDK25!\bin;!PATH!"
)
exit /b 0

rem ------------------------------------------------------------
rem Gradle 8.9（Forge 构建专用）
rem ------------------------------------------------------------
:ensure_gradle89
echo.
echo ==^> Gradle 8.9 (Forge 构建专用)
if exist "%GRADLE89_BIN%" (
    echo     [OK] Already present at %GRADLE89_DIR%
    exit /b 0
)
where curl.exe >nul 2>&1
if errorlevel 1 (
    echo     [FAIL] curl.exe not found
    exit /b 1
)
where tar.exe >nul 2>&1
if errorlevel 1 (
    echo     [FAIL] tar.exe not found ^(Windows 10 1803+ required^)
    exit /b 1
)
if not exist "%CACHE_DIR%" mkdir "%CACHE_DIR%"
echo     Downloading %GRADLE89_URL% ...
curl.exe -L --fail --retry 3 --retry-delay 2 -o "%GRADLE89_ZIP%" "%GRADLE89_URL%"
if errorlevel 1 (
    if exist "%GRADLE89_ZIP%" del "%GRADLE89_ZIP%"
    echo     [FAIL] download failed
    exit /b 1
)
if exist "%GRADLE89_DIR%" rd /s /q "%GRADLE89_DIR%"
tar.exe -xf "%GRADLE89_ZIP%" -C "%PROJECT_ROOT%"
if errorlevel 1 (
    if exist "%GRADLE89_ZIP%" del "%GRADLE89_ZIP%"
    echo     [FAIL] extraction failed
    exit /b 1
)
del "%GRADLE89_ZIP%" >nul 2>&1
if not exist "%GRADLE89_BIN%" (
    echo     [FAIL] Gradle 8.9 extraction failed: %GRADLE89_BIN%
    exit /b 1
)
echo     [OK] Extracted to %GRADLE89_DIR%
exit /b 0
