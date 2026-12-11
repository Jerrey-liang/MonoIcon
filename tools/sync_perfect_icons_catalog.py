"""Refresh the exact package pairs and Git blob IDs for PerfectIcons.UPSTREAM_COMMIT."""
import json
import re
from pathlib import Path
from urllib.request import urlopen


root = Path(__file__).resolve().parents[1]
source = root / "app/src/main/java/com/jerrey/monoicon/theme/mask/PerfectIcons.kt"
commit = re.search(r'const val UPSTREAM_COMMIT = "([a-f0-9]{40})"', source.read_text(encoding="utf-8")).group(1)
api = "https://api.github.com/repos/pzcn/Perfect-Icons-Completion-Project/git"
with urlopen(f"{api}/commits/{commit}", timeout=60) as response:
    revision = json.load(response)
if revision["sha"] != commit:
    raise ValueError("Unexpected Perfect Icons revision")
root_tree = revision["tree"]["sha"]
with urlopen(f"{api}/trees/{root_tree}?recursive=1", timeout=60) as response:
    tree = json.load(response)
if tree["truncated"] or tree["sha"] != root_tree:
    raise ValueError("Incomplete Perfect Icons tree")

path = re.compile(r"icons/([A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*)*)/([01])\.png")
pairs = {}
for entry in tree["tree"]:
    match = path.fullmatch(entry["path"])
    if match and entry["type"] == "blob" and entry["mode"] in ("100644", "100755"):
        pairs.setdefault(match[1], {})[match[2]] = entry["sha"]

rows = [f"{name}\t{layers['0']}\t{layers['1']}" for name, layers in sorted(pairs.items()) if len(layers) == 2]
catalog = root / "app/src/main/assets/perfect-icons/packages.tsv"
catalog.write_text("\n".join([commit, *rows, ""]), encoding="ascii", newline="\n")
print(f"Wrote {len(rows)} exact package pairs")
