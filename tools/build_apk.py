"""编译、压缩、打包并签名安装包。用法：py tools/build_apk.py

要 JDK 21（环境变量 POWER_JDK，默认 D:/AGY/.tools/jdk21）。安卓版依赖先用 resolve.py 拉到 .deps/android。
用 POWER_SIGNING_DIR 指定原签名目录。缺少签名时停止，避免误用新证书。
"""
import hashlib
import os
import re
import shutil
import subprocess
import sys
import urllib.request
import zipfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

VERSION_NAME, VERSION_CODE = "2.5.0", 25
MIN_SDK, TARGET_SDK = 33, 36

ROOT = Path(__file__).resolve().parent.parent
TOOLS = ROOT / ".deps" / "tools"
LIBS = ROOT / ".deps" / "android"
OUT = ROOT / "build" / "android"
SIGNING = Path(os.environ.get("POWER_SIGNING_DIR", ROOT / "signing")).resolve()
JDK = Path(os.environ.get("POWER_JDK", "D:/AGY/.tools/jdk21")) / "bin"

CENTRAL = "https://repo1.maven.org/maven2/"
GOOGLE = "https://dl.google.com/android/maven2/"
DOWNLOADS = {
    "r8-9.6.3.jar": (GOOGLE + "com/android/tools/r8/9.6.3/r8-9.6.3.jar", "09090b588cf8f8d2c7dcf3a785db3a9c40d62d5c"),
    "aapt2-9.5.3-windows.jar": (
        GOOGLE + "com/android/tools/build/aapt2/9.5.3-16666295/aapt2-9.5.3-16666295-windows.jar", "bae5037fd082378ef76cdb29fa16068973bbce53"),
    "apksig-9.5.3.jar": (GOOGLE + "com/android/tools/build/apksig/9.5.3/apksig-9.5.3.jar", "4b5fb2950c949258167c18b868e66d7a6f49ec3a"),
    "android-all-17.jar": (
        CENTRAL + "org/robolectric/android-all/17-robolectric-16653203/android-all-17-robolectric-16653203.jar",
        "c365808bd605a5c7f9929054e199ca6d32f1eb88"),
}


def run(*command, **options):
    subprocess.run([str(part) for part in command], check=True, cwd=ROOT, **options)


def fetch(name):
    """旁边的 DuoVolume 项目用的是同一套工具，有就直接链接过来，不重复占地方。"""
    url, sha1 = DOWNLOADS[name]
    target, neighbor = TOOLS / name, ROOT.parent / "DuoVolume" / ".deps" / name
    if target.exists():
        return
    partial = target.with_suffix(".part")
    partial.unlink(missing_ok=True)
    if neighbor.exists():
        os.link(neighbor, partial)
    else:
        print("下载", url)
        with urllib.request.urlopen(url) as response, open(partial, "wb") as out:
            shutil.copyfileobj(response, out)
    with open(partial, "rb") as f:
        if hashlib.file_digest(f, "sha1").hexdigest() != sha1:
            raise SystemExit(f"{name} 的 SHA-1 不对")
    partial.replace(target)


def android_classes():
    """编译用的安卓类：去掉 java.*，免得和 JDK 自带的重复。"""
    jar = TOOLS / "android-classes.jar"
    if not jar.exists():
        partial = jar.with_suffix(".part")
        with zipfile.ZipFile(TOOLS / "android-all-17.jar") as source, zipfile.ZipFile(partial, "w", zipfile.ZIP_DEFLATED, compresslevel=1) as out:
            for name in source.namelist():
                if name.endswith(".class") and not name.startswith("java/"):
                    out.writestr(name, source.read(name))
        partial.replace(jar)
    return jar


class Library:
    """一个依赖。aar 拆出类、资源、混淆规则和 arm64 的动态库。"""

    def __init__(self, path):
        self.jars, self.res, self.rules, self.package, self.native = [path], None, [], None, []
        if path.suffix != ".aar":
            return
        folder = OUT / "libs" / path.stem
        with zipfile.ZipFile(path) as aar:
            aar.extractall(folder)
        self.jars = [f for f in [folder / "classes.jar", *folder.glob("libs/*.jar")] if f.exists()]
        self.rules = [f for f in [folder / "proguard.txt"] if f.exists()]
        self.native = list(folder.glob("jni/arm64-v8a/*.so"))
        if (folder / "res").exists() and any(f.is_file() for f in (folder / "res").rglob("*")):
            self.res = folder / "res"
        if (folder / "R.txt").exists() and (folder / "R.txt").read_text().strip():
            self.package = re.search(r'package="([^"]+)"', (folder / "AndroidManifest.xml").read_text("utf-8"))[1]


def link_resources(libraries):
    # Windows 版 aapt2 对带中文的绝对路径会误报目录不存在。所有子进程的工作目录固定为 ROOT。
    build = OUT.relative_to(ROOT)
    with zipfile.ZipFile(TOOLS / "aapt2-9.5.3-windows.jar") as jar:
        aapt2 = Path(jar.extract("aapt2.exe", OUT))
    framework = OUT / "framework-res.apk"
    with zipfile.ZipFile(TOOLS / "android-all-17.jar") as source, zipfile.ZipFile(framework, "w") as out:
        for name in ("AndroidManifest.xml", "resources.arsc"):
            out.writestr(name, source.read(name))
    folders = [lib.res.relative_to(ROOT) for lib in libraries if lib.res]
    compiled = [build / f"res-{i}.zip" for i in range(len(folders) + 1)]
    with ThreadPoolExecutor(8) as pool:
        list(pool.map(lambda job: run(aapt2, "compile", "--dir", job[0], "-o", job[1]), zip([*folders, "src/android/res"], compiled)))
    packages = sorted({lib.package for lib in libraries if lib.package})
    overlays = [part for zip_ in compiled[1:] for part in ("-R", zip_)]
    run(aapt2, "link", "-I", framework.relative_to(ROOT), "--manifest", "src/android/AndroidManifest.xml", "--auto-add-overlay", "-c", "zh-rCN,b+zh+Hant,en",
        "--min-sdk-version", MIN_SDK, "--target-sdk-version", TARGET_SDK, "--version-code", VERSION_CODE, "--version-name", VERSION_NAME,
        "--compile-sdk-version-code", 37, "--compile-sdk-version-name", 17, "--proguard", build / "aapt.pro",
        "--java", build / "gen", "--extra-packages", ":".join(packages), "-o", build / "resources.apk", compiled[0], *overlays)


def compile_sources(android, jars):
    classpath = os.pathsep.join(map(str, [android, *jars]))
    java = OUT / "java-classes"
    java.mkdir()
    sources = OUT / "java.args"
    sources.write_text("\n".join(f'"{f.as_posix()}"' for f in (OUT / "gen").rglob("*.java")), encoding="utf-8")
    with ThreadPoolExecutor(2) as pool:
        jobs = [
            pool.submit(run, JDK / "javac", "-nowarn", "-encoding", "UTF-8", "--release", 17, "-d", java, f"@{sources}"),
            pool.submit(run, sys.executable, "tools/kotlinc.py", OUT / "classes", classpath, "-Xjdk-release=17", "src/common/kotlin", "src/android/kotlin", OUT / "gen/local", env={**os.environ, "JAVA_HOME": str(JDK.parent)}),
        ]
        for job in jobs:
            job.result()
    merged = OUT / "app.jar"
    with zipfile.ZipFile(merged, "w") as out:
        for folder in (java, OUT / "classes"):
            for file in folder.rglob("*"):
                if file.is_file():
                    out.write(file, file.relative_to(folder).as_posix())
    return merged


def shrink(app, jars, rules):
    """压缩并转成 dex。参数写进 r8.args，tools/robo.sh 用同样的参数另压一份能在电脑上跑的。"""
    dex = OUT / "dex"
    dex.mkdir()
    configs = [part for rule in [ROOT / "tools/rules.pro", OUT / "aapt.pro", *rules] for part in ("--pg-conf", rule)]
    # android-all 里没有 java.*，由 JDK 补上。
    args = ["--release", "--lib", TOOLS / "android-all-17.jar", "--lib", JDK.parent, *configs, app, *jars]
    (OUT / "r8.args").write_text("\n".join(map(str, args)), encoding="utf-8")
    run(JDK / "java", "-Xmx3g", "-cp", TOOLS / "r8-9.6.3.jar", "com.android.tools.r8.R8", "--min-api", MIN_SDK,
        "--pg-map-output", OUT / "mapping.txt", "--output", dex, f"@{OUT / 'r8.args'}")
    return dex


def pack(dex, natives):
    unsigned = OUT / "unsigned.apk"
    with zipfile.ZipFile(OUT / "resources.apk") as resources, zipfile.ZipFile(unsigned, "w") as apk:
        for item in resources.infolist():
            # 系统直接映射资源表，不能压缩。
            stored = item.filename == "resources.arsc" or item.compress_type == zipfile.ZIP_STORED
            apk.writestr(item.filename, resources.read(item), zipfile.ZIP_STORED if stored else zipfile.ZIP_DEFLATED)
        # 协程靠 META-INF/services 里的声明找到安卓的主线程。
        for file in [*sorted(dex.glob("*.dex")), *sorted(dex.glob("META-INF/services/*"))]:
            apk.write(file, file.relative_to(dex).as_posix(), zipfile.ZIP_DEFLATED)
        for so in natives:
            apk.write(so, f"lib/arm64-v8a/{so.name}", zipfile.ZIP_STORED)
    store, password = SIGNING / "powerexempt.p12", SIGNING / "password.txt"
    if "--unsigned" in sys.argv:
        return unsigned
    result = ROOT / f"耗电透视-{VERSION_NAME}.apk"
    run(JDK / "java", "-Dstdout.encoding=UTF-8", "-cp", TOOLS / "apksig-9.5.3.jar", "tools/SignApk.java", unsigned, result, store, password, MIN_SDK)
    return result


def main():
    if sys.argv[1:] not in ([], ["--unsigned"]):
        raise SystemExit("用法：py tools/build_apk.py [--unsigned]")
    if "--unsigned" not in sys.argv and not all((SIGNING / name).is_file() for name in ("powerexempt.p12", "password.txt")):
        raise SystemExit("请将 POWER_SIGNING_DIR 指向原签名目录。仅编译和测试可加 --unsigned。")
    TOOLS.mkdir(parents=True, exist_ok=True)
    shutil.rmtree(OUT, ignore_errors=True)
    OUT.mkdir(parents=True)
    for name in DOWNLOADS:
        fetch(name)
    android = android_classes()
    names = (LIBS / "classpath.txt").read_text("utf-8").split()
    with ThreadPoolExecutor(8) as pool:
        libraries = list(pool.map(lambda name: Library(LIBS / name), names))
    jars = [jar for lib in libraries for jar in lib.jars]
    link_resources(libraries)
    app = compile_sources(android, jars)
    dex = shrink(app, jars, [rule for lib in libraries for rule in lib.rules])
    result = pack(dex, [so for lib in libraries for so in lib.native])
    print(f"完成：{result}（{result.stat().st_size / 1e6:.1f} MB）")


if __name__ == "__main__":
    main()
