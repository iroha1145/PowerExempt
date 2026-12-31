"""调用 Kotlin 编译器（带 Compose 插件）。用法：py kotlinc.py <输出目录> <类路径，用 ; 分隔> [-X 开头的编译选项] <源码目录> [更多源码目录]"""
import os
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
KOTLINC = ROOT / ".deps" / "kotlinc"


def main():
    out, classpath, sources = Path(sys.argv[1]), sys.argv[2], sys.argv[3:]
    extra, sources = [a for a in sources if a.startswith("-X")], [a for a in sources if not a.startswith("-X")]
    java = Path(os.environ["JAVA_HOME"]) / "bin" / "java"
    jars = [str(p) for p in KOTLINC.glob("*.jar")]
    plugin = next(p for p in KOTLINC.glob("*compose-compiler-plugin*.jar"))
    files = [str(p) for d in sources for p in Path(d).rglob("*") if p.suffix in (".kt", ".java")]
    out.mkdir(parents=True, exist_ok=True)
    args = out.parent / f"{out.name}.args"
    options = ["-no-stdlib", "-no-reflect", "-jvm-target", "17", "-Xplugin=" + plugin.as_posix(), "-d", out.as_posix(), "-cp", classpath.replace("\\", "/")]
    args.write_text("\n".join(f'"{x}"' for x in [*options, *extra, *(f.replace("\\", "/") for f in files)]), encoding="utf-8")
    command = [str(java), "-Xmx3g", "-cp", ";".join(jars), "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", f"@{args}"]
    raise SystemExit(subprocess.run(command).returncode)


main()
