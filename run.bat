@echo off
cd /d "%~dp0"
echo Compiling...
javac Main.java
if errorlevel 1 (
  echo.
  echo Could not compile. Install a JDK ^(version 17 or newer^) from https://adoptium.net and try again.
  pause
  exit /b 1
)
echo Starting server at http://localhost:8080  ^(press Ctrl+C to stop^)
start "" http://localhost:8080
java Main
pause
