@echo off
rem Dois cliques aqui ligam o cerebro do Claude. Feche a janela para desligar.
chcp 65001 >nul
cd /d "%~dp0"
if not exist cerebro.properties (
  copy cerebro.properties.exemplo cerebro.properties >nul
  echo Ajuste a pasta do servidor no arquivo que vai abrir, salve e feche.
  notepad cerebro.properties
)
if not defined JAVA_EXE set "JAVA_EXE=java"
"%JAVA_EXE%" -version >nul 2>&1 || (
  echo Java 21 ou mais novo nao encontrado. Instale, ou defina JAVA_EXE com o caminho do java.exe do servidor.
  pause
  exit /b 1
)
"%JAVA_EXE%" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -jar claude-npc-cerebro.jar cerebro.properties
pause
