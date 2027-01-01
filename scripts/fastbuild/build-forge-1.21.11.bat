@echo off
call "%~dp0build-target.bat" forge-1.21.11 %*
exit /b %errorlevel%
