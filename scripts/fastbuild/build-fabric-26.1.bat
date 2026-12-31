@echo off
call "%~dp0build-target.bat" fabric-26.1 %*
exit /b %errorlevel%
