#!/usr/bin/env bash
# 先编译桌面样例并打包 APK。默认使用 Sample，POWER_PHONE_DIR 可选本地只读回放。
set -euo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME="${POWER_JDK:-D:/AGY/.tools/jdk21}"
W=$(cygpath -m "$PWD"); OUT=build/robo; LIBS=.deps/robo
[[ -f build/android/app.jar ]] || { echo '请先运行 tools/build_apk.py。' >&2; exit 1; }
[[ -f $LIBS/classpath.txt ]] || "${POWER_PYTHON:-py}" tools/resolve.py jvm "$LIBS" org.robolectric:robolectric:4.18.1 junit:junit:4.13.2 org.bouncycastle:bcprov-jdk18on:1.86
rm -rf build/robo/classes build/robo/shots build/robo/bin
mkdir -p "$OUT/shots" "$OUT/classes/com/android/tools" "$LIBS/sdk" "$LIBS/x" "$OUT/bin"
PHONE=$(bash tools/fixtures.sh robo)
sdk="$LIBS/sdk/android-all-17-robolectric-16653203.jar"
if [[ ! -f $sdk ]]; then
  ln .deps/tools/android-all-17.jar "$sdk" || cp .deps/tools/android-all-17.jar "$sdk"
fi
sed 's#<application#<uses-sdk android:minSdkVersion="33" android:targetSdkVersion="36" />\n    <application#' src/android/AndroidManifest.xml > $OUT/AndroidManifest.xml
CP="$W/build/android/app.jar"
for jar in build/android/libs/*/classes.jar; do CP="$CP;$W/$jar"; done
while IFS= read -r name || [[ -n $name ]]; do
  name=${name%$'\r'}
  if [[ $name == *.jar ]]; then CP="$CP;$W/.deps/android/$name"; fi
done < .deps/android/classpath.txt
while IFS= read -r name || [[ -n $name ]]; do
  name=${name%$'\r'}
  case $name in
    ''|*kotlin-stdlib*|*annotation-jvm*|*tracing-*|*listenablefuture*) ;; # 安装版自己带了更新的
    *.aar) mkdir -p "$LIBS/x/${name%.aar}"; [[ -f "$LIBS/x/${name%.aar}/classes.jar" ]] || unzip -qo "$LIBS/$name" classes.jar -d "$LIBS/x/${name%.aar}"; CP="$CP;$W/$LIBS/x/${name%.aar}/classes.jar" ;;
    *) CP="$CP;$W/$LIBS/$name" ;;
  esac
done < "$LIBS/classpath.txt"
"${POWER_PYTHON:-py}" tools/kotlinc.py "$OUT/classes" "$CP;$W/.deps/tools/android-classes.jar" src/robo/kotlin > "$OUT/compile.txt" 2>&1 || { cat "$OUT/compile.txt" >&2; exit 1; }
cat > $OUT/One.java <<'E'
import org.junit.runner.*;
public class One { public static void main(String[] a) throws Exception {
  Result r = new JUnitCore().run(Request.method(Class.forName("local.powerexempt.app.AppTest"), a[0]));
  r.getFailures().forEach(f -> System.out.println(f.getTrace()));
  boolean passed = r.wasSuccessful() && r.getRunCount() == 1 && r.getIgnoreCount() == 0 && r.getAssumptionFailureCount() == 0;
  System.out.println((passed ? "通过  " : "失败  ") + a[0] + "  " + r.getRunTime() / 1000 + " 秒");
  System.exit(passed ? 0 : 1); } }
E
"$JAVA_HOME/bin/javac" -encoding UTF-8 -d $OUT/classes -cp "$CP" $OUT/One.java
tests=("$@")
if (( ! $# )); then
  file=src/robo/kotlin/local/powerexempt/app/AppTest.kt
  mapfile -t tests < <(grep -A1 '@Test' "$file" | grep -oE 'fun [A-Za-z0-9_]+' | cut -c5-)
  [[ ${#tests[@]} -gt 0 && ${#tests[@]} -eq $(grep -c '@Test' "$file") ]] || { echo '未能枚举所有测试。' >&2; exit 1; }
fi
for t in "${tests[@]}"; do
  [[ $t =~ ^[A-Za-z_][A-Za-z0-9_]*$ ]] || { echo "无效的测试名：$t" >&2; exit 2; }
done
# 假的 am，只把参数印出来；timeout 放在当前目录，免得用到 Windows 自带的同名程序。
cp /usr/bin/timeout.exe "$OUT/bin/"
printf '#!/bin/sh\necho "am $*"\n' > $OUT/bin/am; chmod +x $OUT/bin/am
# 假的 su 就是 sh，app_process 换成电脑上的 java。只给名字里带 Root 的测试用，别的测试里没有 root。
rm -rf build/robo/su; mkdir -p build/robo/su; cp /usr/bin/sh.exe build/robo/su/su.exe
cat > build/robo/su/app_process <<'E'
#!/bin/sh
echo asked >> "$SU_DIR/asked"
[ -e "$SU_DIR/deny" ] && exit 1
exec "$TEST_JAVA" -cp "$TEST_JAR" local.powerexempt.app.FakeRoot "$TEST_PHONE"
E
chmod +x build/robo/su/app_process
export TEST_JAVA="$JAVA_HOME/bin/java" TEST_JAR="$W/$OUT/classes;$CP" TEST_PHONE="$PHONE/输出"
# 这个变量会让 Windows 不在当前目录里找程序
unset NoDefaultCurrentDirectoryInExePath
export PATH="$(cygpath -u "$PWD")/$OUT/bin:$PATH"; LOGS="$PWD/$OUT"; cd "$OUT/bin"
pids=()
jobs=${POWER_ROBO_JOBS:-5}
[[ $jobs =~ ^[1-9][0-9]*$ ]] || { echo 'POWER_ROBO_JOBS 应为正整数。' >&2; exit 2; }
failed=0
wait_test() {
  local idx=$1 name=${tests[$1]}
  if ! wait "${pids[idx]}" || ! grep -F "通过  $name  " "$LOGS/$name.log"; then
    echo "测试失败或未完成：$name，详见 build/robo/$name.log" >&2
    failed=1
  fi
}
for i in "${!tests[@]}"; do
  if (( i >= jobs )); then wait_test "$((i - jobs))"; fi
  t=${tests[i]} SU=
  if [[ $t == *Root* ]]; then SU="$LOGS/su:"; mkdir -p "$LOGS/su/$t"; fi
  PATH="$SU$PATH" SU_DIR="${SU:+$W/$OUT/su/$t}" timeout 240 "$JAVA_HOME/bin/java" -Xmx1500m -XX:ActiveProcessorCount=4 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -Drobolectric.offline=true -Drobolectric.dependency.dir="$W/$LIBS/sdk" \
    -Drobolectric.usePreinstrumentedJars=false -Drobolectric.pixelCopyRenderMode=hardware -Dphone="$PHONE/输出" -Dshots="$W/$OUT/shots" \
    --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util=ALL-UNNAMED --add-opens java.base/java.io=ALL-UNNAMED -cp "$W/$OUT/classes;$CP;$W/.deps/tools/android-all-17.jar" One "$t" > "$LOGS/$t.log" 2>&1 &
  pids+=($!)
done
for i in "${!tests[@]}"; do
  if (( i + jobs >= ${#tests[@]} )); then wait_test "$i"; fi
done
exit $failed
