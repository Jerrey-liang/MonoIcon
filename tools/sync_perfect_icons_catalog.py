"""Import Perfect Icons from the pinned GitHub ZIP, or check the offline bundle.

python3 tools/sync_perfect_icons_catalog.py --archive /path/to/revision.zip
python3 tools/sync_perfect_icons_catalog.py --check
python3 tools/sync_perfect_icons_catalog.py --check-apk /path/to/app.apk
"""
import argparse
import hashlib
import re
import shutil
import struct
import tempfile
import zipfile
from pathlib import Path
from urllib.request import urlopen


ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "app/src/main/java/com/jerrey/monoicon/theme/mask/PerfectIcons.kt"
COMMIT = re.search(r'const val UPSTREAM_COMMIT = "([a-f0-9]{40})"', SOURCE.read_text(encoding="utf-8"))[1]
BUNDLE = ROOT / "app/src/main/assets/perfect-icons"
REPO = "pzcn/Perfect-Icons-Completion-Project"
LAYER = re.compile(r"icons/([A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*)*)/([01])\.png")
MAX_LAYER = 1024 * 1024


def blob_id(data):
    if not 57 <= len(data) <= MAX_LAYER:
        raise ValueError("Invalid icon size")
    if (data.startswith(b"\x89PNG\r\n\x1a\n\0\0\0\rIHDR") and
            data.endswith(b"\0\0\0\0IEND\xae\x42\x60\x82")):
        dimensions = struct.unpack(">II", data[16:24])
    elif (data.startswith(b"RIFF") and data[8:20] == b"WEBPVP8X\x0a\0\0\0"
          and int.from_bytes(data[4:8], "little") + 8 == len(data) and not data[20] & 2):
        # com.twitter.android/1.png is actually a static extended WebP.
        dimensions = [int.from_bytes(data[i:i+3], "little") + 1 for i in (24, 27)]
    else:
        raise ValueError("Unsupported icon format")
    if not all(0 < n <= 4096 for n in dimensions):
        raise ValueError("Invalid icon dimensions")
    return hashlib.sha1(f"blob {len(data)}\0".encode("ascii") + data).hexdigest()


def check(read, names):
    lines = read("packages.tsv").decode("ascii").splitlines()
    if len(lines) < 2 or lines[0] != COMMIT or not read("NOTICE.md"):
        raise ValueError("Missing attribution or wrong catalog revision")
    packages, blobs = set(), set()
    for row in lines[1:]:
        name, bg, fg = row.split("\t")
        if name in packages or len(name) > 240 or not LAYER.fullmatch(f"icons/{name}/0.png"):
            raise ValueError(f"Invalid or repeated name {name}")
        packages.add(name)
        for blob in (bg, fg):
            if not re.fullmatch(r"[a-f0-9]{40}", blob):
                raise ValueError(f"Invalid blob ID for {name}")
            if blob not in blobs and blob_id(read(f"layers/{blob}.icon")) != blob:
                raise ValueError(f"Layer mismatch for {name} / {blob}")
            blobs.add(blob)
    if set(names) != {f"layers/{blob}.icon" for blob in blobs}:
        raise ValueError("Layer files do not match the catalog")
    print(f"Verified {len(packages)} pairs and {len(blobs)} distinct layers at {COMMIT}")


def check_directory(directory):
    check(lambda path: (directory / path).read_bytes(),
          (f"layers/{file.name}" for file in (directory / "layers").iterdir()))


def build(source, stage):
    layers = stage / "layers"
    layers.mkdir()
    with zipfile.ZipFile(source) as archive:
        if archive.comment != COMMIT.encode("ascii"):
            raise ValueError("Unexpected Perfect Icons archive revision")
        prefix = f"Perfect-Icons-Completion-Project-{COMMIT}/"
        pairs = {}
        for info in archive.infolist():
            match = LAYER.fullmatch(info.filename.removeprefix(prefix))
            if not match or not info.filename.startswith(prefix):
                continue
            if info.file_size > MAX_LAYER or match[2] in pairs.setdefault(match[1], {}):
                raise ValueError(f"Oversized or repeated entry {info.filename}")
            pairs[match[1]][match[2]] = info
        rows = [COMMIT]
        for name, files in sorted(pairs.items()):
            if len(files) != 2:
                continue
            hashes = []
            for layer in ("0", "1"):
                data = archive.read(files[layer])
                blob = blob_id(data)
                hashes.append(blob)
                (layers / f"{blob}.icon").write_bytes(data)
            rows.append("\t".join([name, *hashes]))
        catalog = ("\n".join(rows) + "\n").encode("ascii")
        current = (BUNDLE / "packages.tsv").read_bytes()
        if current.startswith((COMMIT + "\n").encode("ascii")) and current != catalog:
            raise ValueError("The imported files differ from the existing pinned hashes")
        (stage / "packages.tsv").write_bytes(catalog)
        credits = archive.read(prefix + "README.md").decode("utf-8").split("### 致谢", 1)[1]
        attribution = f"# Perfect Icons Completion Project\n\nhttps://github.com/{REPO}/tree/{COMMIT}\n\n### 致谢"
        (stage / "NOTICE.md").write_bytes(
            ("\n".join(line.rstrip() for line in (attribution + credits).strip().splitlines()) + "\n").encode("utf-8"))
    check_directory(stage)
    shutil.copytree(stage, BUNDLE, dirs_exist_ok=True)
    for old in (BUNDLE / "layers").glob("*.icon"):
        if not (layers / old.name).exists():
            old.unlink()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--check", action="store_true")
    mode.add_argument("--check-apk", type=Path)
    mode.add_argument("--archive", type=Path)
    args = parser.parse_args()
    if args.check:
        check_directory(BUNDLE)
    elif args.check_apk:
        prefix = "assets/perfect-icons/"
        with zipfile.ZipFile(args.check_apk) as apk:
            check(lambda path: apk.read(prefix + path),
                  (name.removeprefix(prefix) for name in apk.namelist() if name.startswith(prefix + "layers/")))
    else:
        with tempfile.TemporaryDirectory(dir=ROOT) as temp:
            stage = Path(temp) / "bundle"
            stage.mkdir()
            source = args.archive or (Path(temp) / "upstream.zip")
            if not args.archive:
                with urlopen(f"https://codeload.github.com/{REPO}/zip/{COMMIT}", timeout=120) as response:
                    with source.open("wb") as out:
                        shutil.copyfileobj(response, out)
            build(source, stage)


if __name__ == "__main__":
    main()
