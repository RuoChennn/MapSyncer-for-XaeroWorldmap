@echo off
call "%~dp0build-target.bat" forge-1.20.1 %*
exit /b %errorlevel%
