#!/usr/bin/env bash
# 只编译桌面预览和检查。保留编译器退出码，避免误用上次的结果。
set -eo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME="${POWER_JDK:-D:/AGY/.tools/jdk21}"
CP=$(sed 's|^|.deps/desktop/|' .deps/desktop/classpath.txt | tr -d '\r' | tr '\n' ';')
"${POWER_PYTHON:-py}" tools/kotlinc.py build/desktop/all "$CP" src/common/kotlin src/desktop/kotlin
