@echo off
rem Double-click to start the brain. Close the window to stop. / Dois cliques ligam o cerebro.
chcp 65001 >nul
cd /d "%~dp0"
if not exist companheiro.properties (
  copy companheiro.properties.example companheiro.properties >nul
  echo Edit the file that will open, save and close it.
  notepad companheiro.properties
)
if not defined JAVA_EXE set "JAVA_EXE=java"
"%JAVA_EXE%" -version >nul 2>&1 || (
  echo Java 21 or newer not found. Install it or set JAVA_EXE to the java.exe of your server.
  pause
  exit /b 1
)
"%JAVA_EXE%" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -jar companheiro-cerebro.jar companheiro.properties
pause
