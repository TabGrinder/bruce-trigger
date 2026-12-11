#!/usr/bin/env python3
"""Prepare offline Android assets from three immutable upstream Git trees."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tarfile
import tempfile

PINS = {
    "pocket-buffer": "ebd5a7efaa80d8aa1c2ac2b9f96d42baf20927ef",
    "bruce-arcade": "15f14dd0dcab3301de92b70ff9ef201ac87d72d6",
    "bruce-firmware-themes": "7c53bd546660dae3e479dbf7bcd710730929061c",
}
PROFILES = {
    "adv": ("cardputer-adv", "M5Stack Cardputer ADV themes", "ADV", ".jpg"),
    "cc1101": ("t-embed-cc1101", "LILYGO T-Embed CC1101 Plus themes", "T-Embed", ".png"),
}
KEYS = "wifi ble rf nrf lora fm ir ethernet gps rfid files interpreter clock others wire config".split()


def require(condition, message):
    if not condition:
        raise ValueError(message)


def git(repo, *args, **kwargs):
    return subprocess.run(["git", "-C", str(repo), *args], check=True, **kwargs)


def unpack(name, scratch, cache, local):
    rev = PINS[name]
    repo = (local or cache) / name
    if not local:
        repo.mkdir(parents=True, exist_ok=True)
        git(repo, "init", "-q", "--bare")
        if subprocess.run(["git", "-C", str(repo), "cat-file", "-e", rev], stderr=subprocess.DEVNULL).returncode:
            git(repo, "fetch", "-q", "--depth=1", "https://github.com/TabGrinder/" + name + ".git", rev)
    dest = scratch / name
    with tempfile.TemporaryFile() as archive:
        git(repo, "archive", rev, stdout=archive)
        archive.seek(0)
        with tarfile.open(fileobj=archive) as tar:
            for member in tar:
                if not member.isfile():
                    continue
                parts = Path(member.name).parts
                require(not Path(member.name).is_absolute() and ".." not in parts, "Unsafe archive path")
                out = dest / member.name
                out.parent.mkdir(parents=True, exist_ok=True)
                with out.open("wb") as output:
                    shutil.copyfileobj(tar.extractfile(member), output)
    return dest


def pack(repos, out):
    root = out / "companion"
    root.mkdir(parents=True)
    entries = []
    def add(board, kind, title, group, item, source, files, controls=""):
        prefix = f"{board}/{kind}/{item}"
        dest = root / prefix
        dest.mkdir(parents=True)
        for name in files:
            target = dest / name
            target.parent.mkdir(exist_ok=True)
            shutil.copyfile(source / name, target)
        entries.append(dict(board=board, kind=kind, title=title, group=group, item=item,
                            prefix="companion/" + prefix, files=files, controls=controls))
    for name, path in repos.items():
        shutil.copyfile(path / "LICENSE", root / (name + "-LICENSE"))
    pb = repos["pocket-buffer"] / "app"
    require((pb / "nano.bjs").read_bytes()[:4] == bytes.fromhex("fbac0100"), "Pocket bytecode header")
    add("adv", "Editor", "Pocket Buffer", "Utilities", "nano.bjs", pb, ["nano.bjs"])
    arcade = repos["bruce-arcade"]
    sums = dict(line.split("  ")[::-1] for line in (arcade / "SHA256SUMS").read_text(encoding="utf-8").splitlines())
    for board, (games, device, group, ext) in PROFILES.items():
        controls = {}
        guide = (arcade / "docs/controls.md").read_text(encoding="utf-8").split("## ")
        section = next(s for s in guide if s.startswith("M5Stack" if board == "adv" else "LILYGO"))
        for line in section.splitlines():
            fields = [s.strip() for s in line.split("|")]
            if len(fields) == 4:
                controls[fields[1]] = fields[2]
        scripts = sorted((arcade / "games" / games).glob("*/*.bjs"))
        require(len(scripts) == 9, "Expected nine games for " + board)
        for script in scripts:
            slug = script.parent.name
            suffix = "adv" if board == "adv" else "cc1101"
            require(re.fullmatch("[a-z]+(?:-[a-z]+)*", slug) and script.name == f"{slug}-{suffix}.bjs", str(script))
            data = script.read_bytes()
            require(data[:4] == bytes.fromhex("fbac0100") and
                    hashlib.sha256(data).hexdigest() == sums[script.relative_to(arcade).as_posix()], str(script))
            add(board, "Games", slug.replace("-", " ").title(), "Games", script.name, script.parent, [script.name], controls[slug.replace("-", " ").title()])
        themes = sorted((repos["bruce-firmware-themes"] / device / "Themes").glob("*/theme.json"))
        require(len(themes) == 11, "Expected eleven themes for " + device)
        for manifest in themes:
            folder = manifest.parent
            require(re.fullmatch(r"[0-9]{2}_[a-z0-9_]+", folder.name), str(folder))
            m = json.loads(manifest.read_text(encoding="utf-8"))
            for key in ("priColor", "secColor", "bgColor", "ledColor"):
                require(re.fullmatch("[a-fA-F0-9]{%d}" % (6 if key == "ledColor" else 4), m[key]), key)
            require(m["label"] == 0 and m["border"] == 0, str(manifest))
            if board == "cc1101":
                require(m["ledBright"] == 25 and m["ledEffect"] == 0, "LED profile")
            files = [m[k] for k in KEYS]
            require(len(set(files)) == 16 and all(re.fullmatch(r"menu/[a-z0-9_]+" + re.escape(ext), f)
                                                  for f in files), str(manifest))
            for f in files:
                data = (folder / f).read_bytes()
                require(0 < len(data) <= 512000, f)
                if ext == ".png":
                    require(data[:8] == b"\x89PNG\r\n\x1a\n" and data[16:24] == (320).to_bytes(4,"big") + (140).to_bytes(4,"big")
                            and data[25] == 3, f)
                else:
                    require(data[:2] == b"\xff\xd8" and jpeg_size(data) == (240, 105), f)
            if board == "cc1101":
                preview = (folder / "preview.png").read_bytes()
                require(preview[:8] == data[:8] and preview[16:24] == (320).to_bytes(4, "big") + (170).to_bytes(4, "big"), "Theme preview")
                files.append("preview.png")
            add(board, "Themes", folder.name.split("_", 1)[1].replace("_", " ").title(), group,
                folder.name, folder, [*files, "theme.json"])
            # Firmware's md5 command fingerprints the bytes of this small text manifest.
            entries[-1]["manifestMd5"] = hashlib.md5(manifest.read_bytes(), usedforsecurity=False).hexdigest()
            entries[-1]["menuImages"] = {key: m[key] for key in KEYS}
    (root / "catalog.json").write_text(json.dumps(entries, separators=(",", ":")) + "\n", encoding="utf-8")


def jpeg_size(data):
    offset = 2
    while offset + 9 < len(data) and data[offset] == 255:
        marker = data[offset + 1]
        size = int.from_bytes(data[offset + 2:offset + 4], "big")
        if marker == 0xc0:
            return (int.from_bytes(data[offset+7:offset+9], "big"), int.from_bytes(data[offset+5:offset+7], "big"))
        if size < 2 or marker == 0xda:
            break
        offset += 2 + size
    return None


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--cache", required=True, type=Path)
    args = parser.parse_args()
    local = os.environ.get("BRUCE_CONTENT_REPOS")
    args.out.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=args.out.parent) as tmp:
        work = Path(tmp)
        repos = {n: unpack(n, work, args.cache, Path(local) if local else None) for n in PINS}
        result = work / "output"
        pack(repos, result)
        if args.out.exists():
            shutil.rmtree(args.out)
        result.rename(args.out)


if __name__ == "__main__":
    main()
