@echo off
setlocal
cd /d "%~dp0.."

echo [pixforge] installing core...
call mvn -q install -DskipTests
if errorlevel 1 exit /b 1

for %%m in (opencl vulkan) do (
    echo [pixforge] building %%m backend...
    pushd "backends\%%m"
    call mvn -q package
    if errorlevel 1 (
        popd
        exit /b 1
    )
    popd
)

if not exist "backends\dist" mkdir "backends\dist"
copy /Y "target\pixforge-1.2.0.jar" "backends\dist\" >nul
copy /Y "backends\opencl\target\pixforge-opencl-1.2.0-all.jar" "backends\dist\" >nul
copy /Y "backends\vulkan\target\pixforge-vulkan-1.2.0-all.jar" "backends\dist\" >nul

echo.
echo [pixforge] done: backends\dist
dir /b "backends\dist"
