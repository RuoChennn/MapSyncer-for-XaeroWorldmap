@echo off
call "%~dp0build-target.bat" 26.3 %*
exit /b %errorlevel%
