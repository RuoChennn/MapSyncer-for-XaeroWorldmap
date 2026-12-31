@echo off
call "%~dp0build-target.bat" 26.2 %*
exit /b %errorlevel%
