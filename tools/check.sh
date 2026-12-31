#!/usr/bin/env bash
# 先运行 tools/build.sh。将渲染器的本地库缓存放在工作目录内。
set -e
cd "$(dirname "$0")/.."
export JAVA_HOME="${POWER_JDK:-D:/AGY/.tools/jdk21}"
CP=$(sed 's|^|.deps/desktop/|' .deps/desktop/classpath.txt | tr -d '\r' | tr '\n' ';')
for group in 解析 排版和概览 折叠 返回 配色; do
  "$JAVA_HOME/bin/java" -Xmx900m -XX:ActiveProcessorCount=4 -Duser.home="$(cygpath -m "$PWD")/build/java-home" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp "build/desktop/all;$CP" local.powerexempt.preview.ChecksKt "$group" &
  pids+=($!)
done
failed=0
for pid in "${pids[@]}"; do wait "$pid" || failed=1; done
exit $failed
