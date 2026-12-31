"""从 Maven Central、Google Maven 和 Google Fonts 补齐 .deps 里缺的依赖。由 `py tools/run.py fetch` 调用。

要哪些文件、内容对不对，都以 tools/deps.sha256 为准，已有的文件不重新下载。
"""
from concurrent.futures import ThreadPoolExecutor
import hashlib
from pathlib import Path
import re
import shutil
import urllib.error
import urllib.request

from build_apk import CENTRAL, DOWNLOADS, GOOGLE

ROOT = Path(__file__).resolve().parents[1]
FONT = "https://raw.githubusercontent.com/google/fonts/main/ofl/notosanssc/NotoSansSC%5Bwght%5D.ttf"


def split(name):
    """resolve.py 存的文件名是“组__构件-版本.扩展名”。"""
    group, file = name.split("__", 1)
    artifact, version = re.fullmatch(r"(.+?)-(\d[\w.+-]*)\.(?:jar|aar)", file).groups()
    return group, artifact, version, file


def urls(path):
    if path.name in DOWNLOADS:
        return [DOWNLOADS[path.name][0]]
    if path.suffix == ".ttf":
        return [FONT]
    group, artifact, version, file = split(path.name)
    tail = f"{group.replace('.', '/')}/{artifact}/{version}/{file}"
    return [CENTRAL + tail, GOOGLE + tail]


def intact(path, digest):
    if not path.is_file():
        return False
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest() == digest


def download(path, digest):
    path.parent.mkdir(parents=True, exist_ok=True)
    partial = path.with_name(path.name + ".part")
    for url in urls(path):
        try:
            with urllib.request.urlopen(url, timeout=120) as response, partial.open("wb") as out:
                shutil.copyfileobj(response, out)
        except urllib.error.HTTPError as error:
            if error.code in (403, 404):
                continue
            raise
        if not intact(partial, digest):
            raise SystemExit(f"{path.name} 和 tools/deps.sha256 对不上，来源 {url}")
        partial.replace(path)
        return
    raise SystemExit(f"下载不到 {path.name}")


def fetch():
    entries = [line.split("  ", 1) for line in (ROOT / "tools/deps.sha256").read_text("utf-8").splitlines()]
    files = {ROOT / name: digest for digest, name in entries}
    lists = {path: digest for path, digest in files.items() if path.name == "classpath.txt"}
    with ThreadPoolExecutor(8) as pool:
        whole = list(pool.map(lambda item: intact(*item), files.items()))
        missing = [item for item, ok in zip(files.items(), whole) if not ok and item[0] not in lists]
        print(f"共 {len(files)} 个依赖文件，要下载 {len(missing)} 个。", flush=True)
        list(pool.map(lambda item: download(*item), missing))
    for path in lists:
        names = [file.name for file in files if file.parent == path.parent and file != path]
        path.write_text("\n".join(sorted(names, key=split)), encoding="utf-8", newline="\r\n")
