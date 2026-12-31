#!/usr/bin/env bash
# 编译界面并渲染截图。用法：tools/preview.sh [截图名开头...]；NOBUILD=1 跳过编译。
set -e
cd "$(dirname "$0")/.."
export JAVA_HOME="${POWER_JDK:-D:/AGY/.tools/jdk21}"  # 要 Java 21 以上；不用系统的 JAVA_HOME，它可能是旧版
CP=$(sed 's|^|.deps/desktop/|' .deps/desktop/classpath.txt | tr -d '\r' | tr '\n' ';')
if [ -z "$NOBUILD" ]; then
  tools/build.sh
fi
# 可传入编号前缀。默认分组渲染所有编号预览，不含另外点名的长图。
shots=("$@")
if [ ${#shots[@]} -eq 0 ]; then
  for ((n=1; n<=92; n++)); do
    printf -v prefix '%02d-' "$n"
    index=$(((n-1)%6))
    shots[index]="${shots[index]} $prefix"
  done
fi
for group in "${shots[@]}"; do
  "$JAVA_HOME/bin/java" -Xmx700m -XX:ActiveProcessorCount=4 -Duser.home="$(cygpath -m "$PWD")/build/java-home" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp "build/desktop/all;$CP" local.powerexempt.preview.ShotsKt .deps/fonts/NotoSansSC.ttf build/shots $group &
  pids+=($!)
done
failed=0
for pid in "${pids[@]}"; do wait "$pid" || failed=1; done
exit "$failed"
