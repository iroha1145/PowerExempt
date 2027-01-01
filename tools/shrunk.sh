#!/usr/bin/env bash
# 压缩混淆后的代码在模拟安卓里走一遍 root 读取：真的界面、真的 root 进程、真的命令管道，只有系统命令本身是假的。
# 先编译桌面样例、打包 APK 并运行 tools/robo.sh。可选 POWER_PHONE_DIR 只读回放。
set -euo pipefail
cd "$(dirname "$0")/.."
JDK="${POWER_JDK:-D:/AGY/.tools/jdk21}/bin"; W=$(cygpath -m "$PWD"); OUT=build/shrunk; LIBS=.deps/robo
[[ -f build/android/r8.args && -f $LIBS/sdk/android-all-17-robolectric-16653203.jar ]] || { echo '请先打包并运行 bash tools/robo.sh。' >&2; exit 1; }
rm -rf build/shrunk/shots build/shrunk/bin build/shrunk/classes
mkdir -p "$OUT/shots" "$OUT/bin" "$OUT/classes/com/android/tools"
PHONE=$(bash tools/fixtures.sh shrunk)
if [[ ! $OUT/shrunk.jar -nt build/android/r8.args ]]; then
  rm -f "$OUT/new.jar"
  if ! "$JDK/java" -Xmx3g -cp .deps/tools/r8-9.6.3.jar com.android.tools.r8.R8 --classfile --output "$OUT/new.jar" @build/android/r8.args > "$OUT/r8.log" 2>&1; then
    tail -60 "$OUT/r8.log" >&2
    exit 1
  fi
  mv -f "$OUT/new.jar" "$OUT/shrunk.jar"
fi
sed 's#<application#<uses-sdk android:minSdkVersion="33" android:targetSdkVersion="36" />\n    <application#' src/android/AndroidManifest.xml > $OUT/AndroidManifest.xml
CP="$W/$OUT/shrunk.jar"
while IFS= read -r name || [[ -n $name ]]; do
  name=${name%$'\r'}
  case $name in
    '') ;;
    *.aar) CP="$CP;$W/$LIBS/x/${name%.aar}/classes.jar" ;;
    *) CP="$CP;$W/$LIBS/$name" ;;
  esac
done < "$LIBS/classpath.txt"
for name in annotation-jvm-1.7.0.jar; do [ -f $LIBS/androidx.annotation__$name ] && CP="$CP;$W/$LIBS/androidx.annotation__$name"; done
mkdir -p $LIBS/x/androidx.tracing__tracing-1.1.0; [[ -f $LIBS/x/androidx.tracing__tracing-1.1.0/classes.jar ]] || unzip -qo $LIBS/androidx.tracing__tracing-1.1.0.aar classes.jar -d $LIBS/x/androidx.tracing__tracing-1.1.0
"$JDK/javac" -nowarn -encoding UTF-8 -d $OUT/classes -cp "$CP;$W/.deps/tools/android-classes.jar" src/robo/java/ShrunkTest.java
for name in dumpsys pm am cmd settings logcat; do cp src/robo/bin/fake $OUT/bin/$name; done
# su 就是 sh；app_process 换成电脑上的 java，类名由应用给出，写错了或被压缩掉了都会失败。
cp /usr/bin/sh.exe $OUT/bin/su.exe; cp /usr/bin/timeout.exe $OUT/bin/
cat > "$OUT/bin/app_process" <<'E'
#!/bin/sh
for last; do :; done
exec "$TEST_JAVA" -cp "$TEST_JAR;$TEST_SDK" "$last"
E
chmod +x $OUT/bin/*
unset NoDefaultCurrentDirectoryInExePath
export PHONE FAKE_LOG="$W/$OUT/commands.log" PATH="$(cygpath -u "$PWD")/$OUT/bin:$PATH" LANG=C.UTF-8
export TEST_JAVA="$JDK/java" TEST_JAR="$W/$OUT/shrunk.jar" TEST_SDK="$W/.deps/tools/android-classes.jar"
: > "$FAKE_LOG"
cd "$OUT/bin"
# 不认 --usage 的系统要自动改从完整输出里取，拿到的得和认的系统一样。
usage=$(cat "$W/$OUT/fixtures/usage-command.txt")
[[ $(OLD_SYSTEM=1 sh -c "$usage") == "Unknown option: --usage"$'\n'"$(cat "$PHONE/输出/Usage.txt")" ]] || { echo '系统不认 --usage 时没有换到完整输出。' >&2; exit 1; }
echo "系统不认 --usage 时会换到完整输出"
# 后台服务也要能按类名启动。它看到安装包没了就会退出，用这个办法收掉它。
code=$(mktemp); mkfifo said
CLASSPATH=$(cygpath -w "$code") ./app_process /system/bin --nice-name=x local.powerexempt.app.Resident > said 2>/dev/null &
resident=$!
read -r -t 20 line < said || true
rm -f "$code" said
[[ $line =~ ^[0-9]+\ [0-9a-f]{64} ]] || { kill $resident; echo '压缩后的后台服务没有起来。' >&2; exit 1; }
(exec 3<>"/dev/tcp/127.0.0.1/${line%% *}") 2>/dev/null || true
for _ in 1 2 3 4 5 6 7 8 9 10; do kill -0 $resident 2>/dev/null || break; sleep 0.5; done
if kill -0 $resident 2>/dev/null; then kill $resident; echo '安装包没了，后台服务却没有退出。' >&2; exit 1; fi
echo "压缩后的后台服务能启动，也会自己退出"
timeout 110 "$JDK/java" -Xmx1500m -XX:ActiveProcessorCount=6 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -Drobolectric.offline=true -Drobolectric.dependency.dir="$W/$LIBS/sdk" \
  -Drobolectric.usePreinstrumentedJars=false -Drobolectric.pixelCopyRenderMode=hardware -Dshots="$W/$OUT/shots" \
  -DqueryLog="$FAKE_LOG" -DexpectedCommands="$W/$OUT/fixtures/expected-commands.txt" \
  --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util=ALL-UNNAMED --add-opens java.base/java.io=ALL-UNNAMED \
  -cp "$W/$OUT/classes;$CP;$W/.deps/tools/android-all-17.jar" org.junit.runner.JUnitCore ShrunkTest 2>&1 | tee ../junit.log | sed '/HWUI/d'
grep -Fq 'OK (1 test)' ../junit.log
for shot in 压缩-1-打开 压缩-2-概览 压缩-3-时间线 压缩-4-进程 压缩-5-回收后重开; do
  [[ -s "../shots/$shot.png" ]] || { echo "截图缺失：$shot" >&2; exit 1; }
done
LC_ALL=C sort "$FAKE_LOG" | uniq -c
