@echo off
setlocal
cd /d "%~dp0"
title IARE Campus Shuttle - Local Preview

where node >nul 2>&1
if errorlevel 1 goto nonode
where npm >nul 2>&1
if errorlevel 1 goto nonode

if not exist "static\index.html" (
  echo ERROR: static\index.html was not found.
  echo Please run this file from the extracted project folder.
  pause
  exit /b 1
)

findstr /C:"YOUR-PROJECT" "static\config.js" >nul 2>&1
if not errorlevel 1 (
  echo.
  echo WARNING: Supabase is not configured yet.
  echo Edit static\config.js and add your Supabase Project URL
  echo and anon/publishable key before using bookings.
  echo.
)

echo Starting local website at http://localhost:8080
echo Keep this window open while using the website.
echo Press Ctrl+C to stop the server.
start "" http://localhost:8080
call npx --yes serve static --listen 8080
if errorlevel 1 (
  echo.
  echo Could not start the local web server.
  echo Check your internet connection and that Node.js is installed.
  pause
)
exit /b 0

:nonode
echo Node.js and npm are required to run this project locally.
echo Install the LTS version from https://nodejs.org/
echo Then close and reopen this window and run start.bat again.
pause
exit /b 1
