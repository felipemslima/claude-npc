@echo off
rem Instala o reconhecimento de voz (uma vez so). Acrescente -Cpu para nao usar a placa NVIDIA.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0instalar-voz.ps1" %*
pause
