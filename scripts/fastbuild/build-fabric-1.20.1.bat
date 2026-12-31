@echo off
call "%~dp0build-target.bat" fabric-1.20.1 %*
exit /b %errorlevel%
