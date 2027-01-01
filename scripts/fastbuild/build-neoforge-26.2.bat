@echo off
call "%~dp0build-target.bat" neoforge-26.2 %*
exit /b %errorlevel%
