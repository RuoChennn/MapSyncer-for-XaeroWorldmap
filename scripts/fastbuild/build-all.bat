@echo off
call "%~dp0build-target.bat" all %*
exit /b %errorlevel%
