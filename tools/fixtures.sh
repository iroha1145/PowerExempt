#!/usr/bin/env bash
# 用法：bash tools/fixtures.sh robo|shrunk。标准输出只返回数据根目录，便于测试脚本取值。
set -euo pipefail
cd "$(dirname "$0")/.."
case "${1:-}" in robo|shrunk) suite=$1 ;; *) echo '用法：bash tools/fixtures.sh robo|shrunk' >&2; exit 2 ;; esac
if [[ ! -f build/desktop/all/local/powerexempt/preview/Fixtures.class ]]; then
  echo '未找到测试样例生成器，请先运行 bash tools/build.sh。' >&2
  exit 1
fi
mode=sample
root="build/$suite/fixtures"
if [[ -n ${POWER_PHONE_DIR:-} ]]; then
  mode=replay
  root=$(cygpath -am "$POWER_PHONE_DIR")
  if [[ ! -d "$root/输出" || ( $suite == shrunk && ! -d "$root/原始" ) ]]; then
    echo '请将 POWER_PHONE_DIR 指向含“输出”和“原始”子目录的回放根目录。' >&2
    exit 1
  fi
  echo '只读回放本地数据，生成的日志和截图可能包含隐私，请勿外发。' >&2
fi
cp=$(sed 's|^|.deps/desktop/|' .deps/desktop/classpath.txt | tr -d '\r' | tr '\n' ';')
"${POWER_JDK:-D:/AGY/.tools/jdk21}/bin/java" -cp "build/desktop/all;$cp" local.powerexempt.preview.Fixtures "$suite" "$mode" >&2
cygpath -am "$root"
