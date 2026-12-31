@echo off
call "%~dp0build-target.bat" forge %*
exit /b %errorlevel%
