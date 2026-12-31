"""Windows 本地构建入口。依赖先用 fetch 下载，之后的构建和测试只用本地文件。"""
import argparse
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]


def verify_deps():
    entries = (ROOT / "tools/deps.sha256").read_text(encoding="utf-8").splitlines()
    for entry in entries:
        digest, name = entry.split("  ", 1)
        path = ROOT / name
        if not path.is_file():
            raise SystemExit(f"缺少依赖 {name}，请先运行 py tools/run.py fetch。")
        with path.open("rb") as stream:
            if hashlib.file_digest(stream, "sha256").hexdigest() != digest:
                raise SystemExit(f"依赖和 tools/deps.sha256 对不上：{name}")
    print(f"本地依赖校验通过，共 {len(entries)} 个文件。", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("task", choices=["fetch", "deps", "unsigned", "release", "check", "preview", "test", "all"])
    parser.add_argument("shots", nargs="*", help="preview 可选截图编号前缀，例如 55-")
    args = parser.parse_args()
    if args.shots and args.task != "preview":
        parser.error("只有 preview 接受截图编号。")
    if sys.version_info < (3, 11):
        raise SystemExit("请使用 Python 3.11 或以上版本。")
    if args.task == "fetch":
        from fetch import fetch
        fetch()
    verify_deps()
    if args.task in ("fetch", "deps"):
        return

    candidates = [os.getenv("POWER_JDK"), "D:/AGY/.tools/jdk21", os.getenv("JAVA_HOME")]
    jdk = next((Path(p) for p in candidates if p and (Path(p) / "bin/javac.exe").is_file()), None)
    if not jdk:
        raise SystemExit("未找到 JDK。请把 POWER_JDK 指向 JDK 21 的根目录。")
    env = dict(os.environ, POWER_JDK=jdk.as_posix(), JAVA_HOME=jdk.as_posix(),
               POWER_PYTHON=Path(sys.executable).as_posix(), PYTHONUTF8="1", LANG="C.UTF-8")
    # Python 会把环境变量名改成大写，测试脚本里的 unset 就认不出来，结果用到 Windows 自带的 timeout。
    env.pop("NODEFAULTCURRENTDIRECTORYINEXEPATH", None)
    bash = os.getenv("POWER_BASH") or "C:/Program Files/Git/bin/bash.exe"
    if not Path(bash).is_file() and shutil.which("git"):
        bash = str(Path(shutil.which("git")).resolve().parents[1] / "bin/bash.exe")
    if args.task not in ("release", "unsigned") and not Path(bash).is_file():
        raise SystemExit("请将 POWER_BASH 指向 Git for Windows 的 bin/bash.exe。")

    def run(*command):
        print("运行", *command[1:], flush=True)
        subprocess.run(command, cwd=ROOT, env=env, check=True)

    if args.task in ("check", "preview", "test", "all"):
        run(bash, "tools/build.sh")
    if args.task == "preview":
        env["NOBUILD"] = "1"
        run(bash, "tools/preview.sh", *args.shots)
    if args.task in ("check", "test", "all"):
        run(bash, "tools/check.sh")
    if args.task in ("release", "all"):
        run(sys.executable, "tools/build_apk.py")
    if args.task in ("unsigned", "test"):
        run(sys.executable, "tools/build_apk.py", "--unsigned")
    if args.task in ("test", "all"):
        run(bash, "tools/robo.sh")
        run(bash, "tools/shrunk.sh")


if __name__ == "__main__":
    main()
