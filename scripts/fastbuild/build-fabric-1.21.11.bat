@echo off
call "%~dp0build-target.bat" fabric-1.21.11 %*
exit /b %errorlevel%
