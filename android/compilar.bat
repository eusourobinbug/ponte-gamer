@echo off
rem Compila o APK DEBUG da Ponte Gamer (beta). Resultado: ..\dist\PonteGamer.apk
rem Pre-requisitos: Java 17+ (JAVA_HOME), Gradle (GRADLE ou no PATH) e Android SDK 36 (ANDROID_HOME).
rem APK de release precisa de chave de assinatura propria, fora do repositorio (ver PENDENCIAS.md).
setlocal
cd /d "%~dp0"
if "%JAVA_HOME%"=="" set "JAVA_HOME=C:\Program Files\Android\Android Studio\jbr"
if "%GRADLE%"=="" set "GRADLE=gradle.bat"
if not exist local.properties (
  if "%ANDROID_HOME%"=="" (
    echo Defina ANDROID_HOME apontando para o Android SDK e rode de novo.
    exit /b 1
  )
  >local.properties echo sdk.dir=%ANDROID_HOME:\=/%
)
set "TEMP=%~dp0build\tmp"
set "TMP=%TEMP%"
if not exist "%TEMP%" mkdir "%TEMP%"
call "%GRADLE%" --no-daemon -q assembleDebug
if errorlevel 1 exit /b 1
if not exist "..\dist" mkdir "..\dist"
copy /y "app\build\outputs\apk\debug\app-debug.apk" "..\dist\PonteGamer.apk" >nul
echo APK debug pronto: %~dp0..\dist\PonteGamer.apk
