@echo off
call "%~dp0build-target.bat" neoforge-1.21.1 %*
exit /b %errorlevel%
