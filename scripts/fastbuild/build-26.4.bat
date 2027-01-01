@echo off
call "%~dp0build-target.bat" 26.4 %*
exit /b %errorlevel%
