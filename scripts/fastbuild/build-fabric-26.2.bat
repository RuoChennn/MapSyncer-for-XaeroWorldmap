@echo off
call "%~dp0build-target.bat" fabric-26.2 %*
exit /b %errorlevel%
