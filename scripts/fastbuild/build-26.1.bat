@echo off
call "%~dp0build-target.bat" 26.1 %*
exit /b %errorlevel%
