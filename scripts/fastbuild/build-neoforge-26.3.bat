@echo off
call "%~dp0build-target.bat" neoforge-26.3 %*
exit /b %errorlevel%
