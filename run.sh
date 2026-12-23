#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"
cmd="${1:-demo}"

case "$cmd" in
    test)  exec mvn test ;;
    build) exec mvn -DskipTests=true package ;;
    clean) exec mvn clean ;;
esac

if ! command -v java >/dev/null 2>&1; then
    echo "[pixforge] java not found in PATH. Install JDK 21 first." >&2
    exit 1
fi

if [[ ! -f target/classes/com/pixforge/demo/Demo.class ]]; then
    if ! command -v mvn >/dev/null 2>&1; then
        echo "[pixforge] target/classes missing and Maven is not installed." >&2
        echo "[pixforge] Run 'mvn package -DskipTests=true' once, then retry." >&2
        exit 1
    fi
    echo "[pixforge] building..."
    mvn -q -DskipTests=true package
fi

vec=""
if java --add-modules jdk.incubator.vector -version >/dev/null 2>&1; then
    vec="--add-modules jdk.incubator.vector"
fi

case "$cmd" in
    demo)
        exec java $vec -cp target/classes com.pixforge.demo.Demo
        ;;
    jar)
        jar_file="$(ls -1t target/pixforge-*-demo.jar 2>/dev/null | head -n1 || true)"
        if [[ -z "$jar_file" ]]; then
            if ! command -v mvn >/dev/null 2>&1; then
                echo "[pixforge] packaged demo jar not found and Maven is not installed." >&2
                exit 1
            fi
            echo "[pixforge] packaging..."
            mvn -q -DskipTests=true package
            jar_file="$(ls -1t target/pixforge-*-demo.jar 2>/dev/null | head -n1 || true)"
        fi
        if [[ -z "$jar_file" ]]; then
            echo "[pixforge] packaged demo jar not found." >&2
            exit 1
        fi
        echo "[pixforge] running $jar_file"
        exec java $vec -jar "$jar_file"
        ;;
    shot)
        exec java $vec -cp target/classes com.pixforge.demo.Demo --shot
        ;;
    showcase)
        exec java $vec -Djava.awt.headless=true -cp target/classes com.pixforge.demo.Showcase
        ;;
    *)
        echo "Usage: ./run.sh [demo|jar|shot|showcase|test|build|clean]" >&2
        exit 2
        ;;
esac
