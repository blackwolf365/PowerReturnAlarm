@echo off
setlocal

set "GRADLE_VERSION=8.13"
if not defined GRADLE_USER_HOME set "GRADLE_USER_HOME=%USERPROFILE%\.gradle"
set "PR_GRADLE_CACHE=%GRADLE_USER_HOME%\powerreturnalarm"
set "GRADLE_HOME=%PR_GRADLE_CACHE%\gradle-%GRADLE_VERSION%"

if not exist "%GRADLE_HOME%\bin\gradle.bat" (
    echo Downloading Gradle %GRADLE_VERSION% from services.gradle.org ...
    if not exist "%PR_GRADLE_CACHE%" mkdir "%PR_GRADLE_CACHE%"
    powershell -NoLogo -NoProfile -ExecutionPolicy Bypass -Command "$ErrorActionPreference='Stop'; $ProgressPreference='SilentlyContinue'; [Net.ServicePointManager]::SecurityProtocol=[Net.SecurityProtocolType]::Tls12; $zip=Join-Path $env:TEMP 'gradle-%GRADLE_VERSION%-bin.zip'; Invoke-WebRequest -Uri 'https://services.gradle.org/distributions/gradle-%GRADLE_VERSION%-bin.zip' -OutFile $zip; Expand-Archive -LiteralPath $zip -DestinationPath $env:PR_GRADLE_CACHE -Force; Remove-Item -LiteralPath $zip -Force"
    if errorlevel 1 (
        echo Failed to download or extract Gradle.
        exit /b 1
    )
)

call "%GRADLE_HOME%\bin\gradle.bat" %*
exit /b %ERRORLEVEL%
