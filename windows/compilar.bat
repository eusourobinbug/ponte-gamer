@echo off
rem Compila a Ponte Gamer para Windows (exe unico, nao precisa instalar o .NET).
rem Resultado: ..\dist\PonteGamer-Windows\PonteGamer.exe + wireguard.dll + licenca
rem Pre-requisitos: .NET SDK 10 (DOTNET ou dotnet no PATH) e o wireguard.dll oficial
rem em PonteGamer\nativo\wireguard.dll (ver PonteGamer\nativo\LEIA-ME.txt).
setlocal
cd /d "%~dp0"
if "%DOTNET%"=="" set "DOTNET=dotnet"
if not exist "PonteGamer\nativo\wireguard.dll" (
  echo Falta PonteGamer\nativo\wireguard.dll - baixe o wireguard-nt oficial e siga PonteGamer\nativo\LEIA-ME.txt
  exit /b 1
)
"%DOTNET%" publish PonteGamer\PonteGamer.csproj -c Release -r win-x64 --self-contained true ^
  -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -p:DebugType=none -p:EnableCompressionInSingleFile=true ^
  -o "..\dist\PonteGamer-Windows" -nologo -v q
if errorlevel 1 exit /b 1
del /q "..\dist\PonteGamer-Windows\*.pdb" 2>nul
copy /y "..\licencas\wireguard-nt-LICENSE.txt" "..\dist\PonteGamer-Windows\wireguard-nt-LICENSE.txt" >nul
echo Pronto: %~dp0..\dist\PonteGamer-Windows\PonteGamer.exe
