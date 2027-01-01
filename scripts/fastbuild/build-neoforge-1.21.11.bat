@echo off
call "%~dp0build-target.bat" neoforge-1.21.11 %*
exit /b %errorlevel%
