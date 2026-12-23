@echo off
setlocal
cd /d "%~dp0"
set "MODE=%~1"
if "%MODE%"=="" set "MODE=auto"
if not exist "dist\pixforge-1.2.0.jar" (
    echo [pixforge] dist not found, run build.bat first.
    exit /b 1
)
java -Dpixforge.accelerator=%MODE% -cp "dist/*" com.pixforge.demo.Demo
