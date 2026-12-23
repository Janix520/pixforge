#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

echo "[pixforge] installing core..."
mvn -q install -DskipTests

for module in opencl vulkan; do
    echo "[pixforge] building $module backend..."
    mvn -q -f "backends/$module/pom.xml" package
done

mkdir -p backends/dist
cp target/pixforge-1.2.0.jar backends/dist/
cp backends/opencl/target/pixforge-opencl-1.2.0-all.jar backends/dist/
cp backends/vulkan/target/pixforge-vulkan-1.2.0-all.jar backends/dist/
echo "[pixforge] done: backends/dist"
ls -1 backends/dist
