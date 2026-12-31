@echo off
call "%~dp0build-target.bat" fabric-1.21.1 %*
exit /b %errorlevel%
