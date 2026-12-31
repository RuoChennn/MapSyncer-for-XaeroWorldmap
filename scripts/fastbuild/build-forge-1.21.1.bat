@echo off
call "%~dp0build-target.bat" forge-1.21.1 %*
exit /b %errorlevel%
