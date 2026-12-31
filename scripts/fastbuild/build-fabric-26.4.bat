@echo off
call "%~dp0build-target.bat" fabric-26.4 %*
exit /b %errorlevel%
