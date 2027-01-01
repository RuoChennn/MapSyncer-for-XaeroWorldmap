@echo off
call "%~dp0build-target.bat" fabric-26.3 %*
exit /b %errorlevel%
