@echo off
call "%~dp0build-target.bat" neoforge-26.1 %*
exit /b %errorlevel%
