@echo off
call "%~dp0build-target.bat" neoforge-26.4 %*
exit /b %errorlevel%
