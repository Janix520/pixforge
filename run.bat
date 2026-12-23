@echo off
setlocal enabledelayedexpansion
chcp 65001 >nul
cd /d "%~dp0"

set "CMD=%~1"
if "%CMD%"=="" set "CMD=demo"

if /I "%CMD%"=="test" (
    call mvn test
    exit /b !ERRORLEVEL!
)
if /I "%CMD%"=="build" (
    call mvn -DskipTests=true package
    exit /b !ERRORLEVEL!
)
if /I "%CMD%"=="clean" (
    call mvn clean
    exit /b !ERRORLEVEL!
)

where java >nul 2>nul
if errorlevel 1 (
    echo [pixforge] java not found in PATH. Install JDK 21 first.
    exit /b 1
)

if not exist "target\classes\com\pixforge\demo\Demo.class" (
    where mvn >nul 2>nul
    if errorlevel 1 (
        echo [pixforge] target\classes missing and Maven is not installed.
        echo [pixforge] Run "mvn package -DskipTests=true" once, then retry.
        exit /b 1
    )
    echo [pixforge] building...
    call mvn -q -DskipTests=true package
    if errorlevel 1 (
        echo [pixforge] build failed.
        exit /b 1
    )
)

rem Vector API is optional; use it only when the current JDK supports it.
set "VEC="
java --add-modules jdk.incubator.vector -version >nul 2>nul
if not errorlevel 1 set "VEC=--add-modules jdk.incubator.vector"

if /I "%CMD%"=="demo" (
    java %VEC% -cp "target\classes" com.pixforge.demo.Demo
    exit /b !ERRORLEVEL!
)

if /I "%CMD%"=="jar" (
    set "JAR="
    for %%f in (target\pixforge-*-demo.jar) do set "JAR=%%~ff"
    if not defined JAR (
        where mvn >nul 2>nul
        if errorlevel 1 (
            echo [pixforge] packaged demo jar not found and Maven is not installed.
            exit /b 1
        )
        echo [pixforge] packaging...
        call mvn -q -DskipTests=true package
        if errorlevel 1 exit /b 1
        for %%f in (target\pixforge-*-demo.jar) do set "JAR=%%~ff"
    )
    if not defined JAR (
        echo [pixforge] packaged demo jar not found.
        exit /b 1
    )
    echo [pixforge] running !JAR!
    java %VEC% -jar "!JAR!"
    exit /b !ERRORLEVEL!
)

if /I "%CMD%"=="shot" (
    java %VEC% -cp "target\classes" com.pixforge.demo.Demo --shot
) else if /I "%CMD%"=="showcase" (
    java %VEC% -Djava.awt.headless=true -cp "target\classes" com.pixforge.demo.Showcase
) else (
    echo Usage: run.bat [demo^|jar^|shot^|showcase^|test^|build^|clean]
    exit /b 2
)

exit /b %ERRORLEVEL%
