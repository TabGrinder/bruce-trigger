#!/usr/bin/env python3
"""Compare an actual APK against upstream install folders, independently of the asset builder."""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess
import tempfile
import zipfile
from prepare_content import PINS, unpack

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("repos", nargs="?", type=Path, help="parent of clean checkouts of the three pinned repositories")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory() as tmp:
        if args.repos is None:
            args.repos = Path(tmp)
            cache = Path(__file__).resolve().parents[1] / ".gradle/companion-repos"
            for name in PINS:
                unpack(name, args.repos, cache, None)
        else:
            check_pins(args.repos)
        verify(args.apk, args.repos)


def check_pins(repos):
    for name, pinned in PINS.items():
        repo = repos / name
        head = subprocess.check_output(["git", "-C", str(repo), "rev-parse", "HEAD"], text=True).strip()
        if head != pinned or subprocess.check_output(["git", "-C", str(repo), "status", "--porcelain", "--untracked-files=no"]):
            raise ValueError("Expected clean pinned checkout: " + name)


def verify(apk_file, repos):
    with zipfile.ZipFile(apk_file) as apk:
        prefix = "assets/companion/"
        catalog_name = prefix + "catalog.json"
        catalog = json.loads(apk.read(catalog_name))
        expected = {catalog_name}
        counts = {}
        for e in catalog:
            board, kind, name = e["board"], e["kind"], e["item"]
            if kind == "Editor":
                source = repos / "pocket-buffer/app" / name
            elif kind == "Games":
                group = "cardputer-adv" if board == "adv" else "t-embed-cc1101"
                slug = name.rsplit("-", 1)[0]
                source = repos / "bruce-arcade/games" / group / slug / name
                if not e["controls"]:
                    raise ValueError("Missing game controls")
            elif kind == "Themes":
                device = "M5Stack Cardputer ADV themes" if board == "adv" else "LILYGO T-Embed CC1101 Plus themes"
                source = repos / "bruce-firmware-themes" / device / "Themes" / name
                raw = (source/"theme.json").read_bytes()
                manifest = json.loads(raw)
                images = {k: v for k,v in manifest.items() if isinstance(v,str) and v.startswith("menu/")}
                if len(images)!=16 or images!=e["menuImages"] or e["manifestMd5"]!=hashlib.md5(raw,usedforsecurity=False).hexdigest():
                    raise ValueError("Wrong menu mapping or fingerprint: " + str(source))
            else:
                raise ValueError(kind)
            paths = sorted(p for p in source.rglob("*") if p.is_file()) if source.is_dir() else [source]
            files = {p.relative_to(source).as_posix() if source.is_dir() else p.name: p for p in paths}
            if set(files) != set(e["files"]):
                raise ValueError("Missing or extra file: " + str(source))
            for leaf, p in files.items():
                key = "assets/" + e["prefix"] + "/" + leaf
                if key in expected or apk.read(key) != p.read_bytes():
                    raise ValueError("Duplicate or changed payload: " + key)
                expected.add(key)
            counts[(board, kind)] = counts.get((board, kind), 0) + 1
        if counts != {("adv","Editor"):1,("adv","Games"):9,("cc1101","Games"):9,
                      ("adv","Themes"):11,("cc1101","Themes"):11}:
            raise ValueError(str(counts))
        for name in PINS:
            path = prefix + name + "-LICENSE"
            if apk.read(path) != (repos / name / "LICENSE").read_bytes():
                raise ValueError("License mismatch")
            expected.add(path)
        if expected != {n for n in apk.namelist() if n.startswith(prefix)} or apk.testzip():
            raise ValueError("Unexpected/missing APK entry or failed CRC")
    print(f"41 catalog entries, {len(expected)-4} payloads and 3 licenses match. APK SHA-256 {hashlib.sha256(apk_file.read_bytes()).hexdigest()}")

if __name__ == "__main__":
    main()
