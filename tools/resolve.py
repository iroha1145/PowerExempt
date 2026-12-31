"""并行解析并下载 Maven 依赖。用法：py resolve.py <jvm|android> <输出目录> <g:a:v> [更多坐标]

优先读 Gradle Module Metadata（能正确选到 KMP 的平台变体），没有时退回 POM。同一模块取最高版本。
输出目录里会生成 classpath.txt（每行一个文件名）。
"""
import hashlib
import json
import re
import sys
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

REPOS = ["https://repo1.maven.org/maven2/", "https://dl.google.com/android/maven2/"]
CACHE = Path(__file__).resolve().parent.parent / ".deps" / "meta"
NS = "{http://maven.apache.org/POM/4.0.0}"


def fetch(path):
    cached = CACHE / hashlib.sha1(path.encode()).hexdigest()
    if cached.exists():
        data = cached.read_bytes()
        return data or None
    google_first = path.startswith(("androidx/", "com/android/", "com/google/android/"))
    for repo in reversed(REPOS) if google_first else REPOS:
        try:
            with urllib.request.urlopen(repo + path, timeout=60) as r:
                data = r.read()
            cached.write_bytes(data)
            return data
        except urllib.error.HTTPError as e:
            if e.code not in (403, 404):
                raise
    cached.write_bytes(b"")
    return None


def base(g, a, v):
    return f"{g.replace('.', '/')}/{a}/{v}/"


def version_key(v):
    parts = re.split(r"[.\-+]", v)
    rank = {"alpha": -4, "beta": -3, "rc": -2, "snapshot": -5}
    key = []
    for p in parts:
        m = re.match(r"([a-zA-Z]*)(\d*)$", p)
        word, num = (m.group(1).lower(), m.group(2)) if m else (p.lower(), "")
        key.append((rank.get(word, 0 if not word else -1), int(num) if num else 0))
    while len(key) < 6:
        key.append((0, 0))
    return key


def pom_props(g, a, v, depth=0):
    raw = fetch(base(g, a, v) + f"{a}-{v}.pom")
    if raw is None:
        return None, {}, {}
    root = ET.fromstring(raw)
    props, managed = {}, {}
    parent = root.find(NS + "parent")
    if parent is not None and depth < 6:
        pg, pa, pv = (parent.findtext(NS + t) for t in ("groupId", "artifactId", "version"))
        _, props, managed = pom_props(pg, pa, pv, depth + 1)
        props, managed = dict(props), dict(managed)
    for p in root.findall(f"{NS}properties/*"):
        props[p.tag.replace(NS, "")] = (p.text or "").strip()
    props.update({"project.version": v, "project.groupId": g, "pom.version": v})
    sub = lambda s: re.sub(r"\$\{([^}]+)\}", lambda m: props.get(m.group(1), m.group(0)), s or "").strip()
    for d in root.findall(f"{NS}dependencyManagement/{NS}dependencies/{NS}dependency"):
        dg, da, dv = (sub(d.findtext(NS + t)) for t in ("groupId", "artifactId", "version"))
        if d.findtext(NS + "scope") == "import":
            _, _, imported = pom_props(dg, da, dv, depth + 1)
            for k, val in imported.items():
                managed.setdefault(k, val)
        else:
            managed[(dg, da)] = dv
    return root, props, managed


def from_pom(g, a, v):
    root, props, managed = pom_props(g, a, v)
    if root is None:
        raise SystemExit(f"找不到 {g}:{a}:{v}")
    sub = lambda s: re.sub(r"\$\{([^}]+)\}", lambda m: props.get(m.group(1), m.group(0)), s or "").strip()
    deps = []
    for d in root.findall(f"{NS}dependencies/{NS}dependency"):
        if d.findtext(NS + "scope") in ("test", "provided", "system") or d.findtext(NS + "optional") == "true":
            continue
        dg, da, dv = (sub(d.findtext(NS + t)) for t in ("groupId", "artifactId", "version"))
        dv = (dv or managed.get((dg, da), "")).strip("[]")
        if dv and "," not in dv:
            deps.append((dg, da, dv))
    packaging = sub(root.findtext(NS + "packaging")) or "jar"
    files = [] if packaging == "pom" else [f"{a}-{v}.{'aar' if packaging == 'aar' else 'jar'}"]
    return deps, files


def score(attrs, platform):
    if attrs.get("org.gradle.category", "library") != "library":
        return -1
    if attrs.get("org.gradle.usage") != "java-runtime" or "kotlin-metadata" in str(attrs):
        return -1
    kind = attrs.get("org.jetbrains.kotlin.platform.type", "")
    env = attrs.get("org.gradle.jvm.environment", "")
    if platform == "android":
        if kind == "androidJvm" or env == "android":
            return 3 - (1 if attrs.get("com.android.build.api.attributes.BuildTypeAttr") == "debug" else 0)
        return 1 if kind in ("jvm", "") else -1
    if kind == "androidJvm" or env == "android":
        return -1
    return 3 if kind == "jvm" else 1


def from_module(g, a, v, platform):
    raw = fetch(base(g, a, v) + f"{a}-{v}.module")
    if raw is None:
        return None
    variants = [(score(x.get("attributes", {}), platform), x) for x in json.loads(raw)["variants"]]
    variants = [x for x in variants if x[0] > 0]
    if not variants:
        return None
    best = max(variants, key=lambda x: x[0])[1]
    if "available-at" in best:
        at = best["available-at"]
        return [(at["group"], at["module"], at["version"])], []
    deps, constraints = [], []
    for d in best.get("dependencies", []):
        if d.get("attributes", {}).get("org.gradle.category") in ("platform", "enforced-platform"):
            continue
        ver = d.get("version", {})
        dv = ver.get("strictly") or ver.get("requires") or ver.get("prefers")
        if dv:
            deps.append((d["group"], d["module"], dv.strip("[]")))
    for d in best.get("dependencyConstraints", []):
        ver = d.get("version", {}).get("requires")
        if ver:
            constraints.append((d["group"], d["module"], ver))
    return deps, [f["url"] for f in best.get("files", [])], constraints


def describe(coord, platform):
    result = from_module(*coord, platform)
    if result is None:
        result = from_pom(*coord)
    return (*result, [])[:3]


def resolve(roots, platform):
    chosen, info = {}, {}
    with ThreadPoolExecutor(24) as pool:
        for _ in range(30):
            reachable, queue, wanted = set(), [(g, a) for g, a, _ in roots], {}
            for g, a, v in roots:
                chosen[(g, a)] = max(chosen.get((g, a), v), v, key=version_key)
            changed = False
            while queue:
                todo = [m for m in dict.fromkeys(queue) if m not in reachable]
                queue = []
                missing = [(*m, chosen[m]) for m in todo if (*m, chosen[m]) not in info]
                for coord, value in zip(missing, pool.map(lambda c: describe(c, platform), missing)):
                    info[coord] = value
                values = {m: info[(*m, chosen[m])] for m in todo}
                for m in todo:
                    reachable.add(m)
                    deps, _, constraints = values[m]
                    for g, a, v in constraints:
                        wanted[(g, a)] = max(wanted.get((g, a), v), v, key=version_key)
                    for g, a, v in deps:
                        old = chosen.get((g, a))
                        if old is None or version_key(v) > version_key(old):
                            chosen[(g, a)] = v
                            changed = True
                        queue.append((g, a))
            for m, v in wanted.items():
                if m in reachable and version_key(v) > version_key(chosen[m]):
                    chosen[m] = v
                    changed = True
            if not changed:
                return {(*m, chosen[m]): info[(*m, chosen[m])][1] for m in sorted(reachable)}
    raise SystemExit("依赖没有收敛")


def download(job, out):
    (g, a, v), name = job
    target = out / f"{g}__{name.split('/')[-1]}"
    if not target.exists():
        path = base(g, a, v) + name
        for repo in REPOS:
            try:
                with urllib.request.urlopen(repo + path, timeout=300) as r:
                    data = r.read()
                break
            except urllib.error.HTTPError as e:
                if e.code not in (403, 404):
                    raise
        else:
            raise SystemExit(f"下载不到 {name}")
        sha = urllib.request.urlopen(repo + path + ".sha1", timeout=60).read().decode().split()[0].strip()
        if hashlib.sha1(data).hexdigest() != sha:
            raise SystemExit(f"{name} 的 SHA-1 不对")
        target.write_bytes(data)
    return target.name


def main():
    platform, out, coords = sys.argv[1], Path(sys.argv[2]), sys.argv[3:]
    CACHE.mkdir(parents=True, exist_ok=True)
    out.mkdir(parents=True, exist_ok=True)
    resolved = resolve([tuple(c.split(":")) for c in coords], platform)
    jobs = [(coord, name) for coord, files in resolved.items() for name in files]
    with ThreadPoolExecutor(16) as pool:
        names = list(pool.map(lambda j: download(j, out), jobs))
    (out / "classpath.txt").write_text("\n".join(names), encoding="utf-8")
    size = sum((out / n).stat().st_size for n in names) / 1e6
    print(f"{platform}: {len(names)} 个文件，{size:.0f} MB")


main()
