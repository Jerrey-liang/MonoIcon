"""Run in the stats branch checkout. Only publish complete download totals."""

import json
import os
from pathlib import Path
import subprocess

MAIN = "Jerrey-liang/MonoIcon"
LSPOSED = "Xposed-Modules-Repo/com.jerrey.monoicon"
DATA = Path("stats.json")


def downloads(repo: str) -> int:
    counts = subprocess.check_output(
        ["gh", "api", "--paginate", f"repos/{repo}/releases?per_page=100",
         "--jq", ".[] | select(.draft == false) | .assets[].download_count"],
        text=True,
    ).splitlines()
    if not counts or not all(n.isdecimal() for n in counts):
        raise ValueError(f"Missing or invalid download counts for {repo}")
    return sum(map(int, counts))


def visitors(token: str) -> int | None:
    try:
        count = subprocess.check_output(
            ["gh", "api", f"repos/{MAIN}/traffic/views", "--jq", ".uniques"],
            env={**os.environ, "GH_TOKEN": token}, text=True,
        ).strip()
        if count.isdecimal():
            return int(count)
    except subprocess.CalledProcessError:
        pass
    print("::warning::Could not refresh visitors, keeping the previous count")
    previous = json.loads(DATA.read_text()).get("visitors_14d") if DATA.exists() else None
    return previous if isinstance(previous, int) and previous >= 0 else None


def render(stats: dict[str, int]) -> str:
    badges = [("总下载次数", stats["total"], "#238636")]
    if "visitors_14d" in stats:
        badges.append(("近14天独立访客", stats["visitors_14d"], "#007ec6"))

    title = " · ".join(f"{label}: {value}" for label, value, _ in badges)
    parts = []
    x = 0
    for label, value, color in badges:
        # Reserve a full 11px for each Chinese character and 7px for each digit.
        left = 12 + sum(7 if c.isascii() else 11 for c in label)
        right = 12 + 7 * len(str(value))
        width = left + right
        parts.append(f'''  <g transform="translate({x} 0)">
    <rect width="{width}" height="20" rx="3" fill="#555"/>
    <rect x="{left}" width="{right}" height="20" rx="3" fill="{color}"/>
    <rect x="{left}" width="3" height="20" fill="{color}"/>
    <text x="{left / 2}" y="14">{label}</text>
    <text x="{left + right / 2}" y="14">{value}</text>
  </g>''')
        x += width + 4

    groups = "\n".join(parts)
    return f'''<svg xmlns="http://www.w3.org/2000/svg" width="{x - 4}" height="20"
     role="img" aria-label="{title}" fill="white" text-anchor="middle"
     font-family="Verdana,DejaVu Sans,sans-serif" font-size="11">
  <title>{title}</title>
{groups}
</svg>
'''


def main() -> None:
    monoicon = downloads(MAIN)
    lsposed = downloads(LSPOSED)
    stats = {"monoicon": monoicon, "lsposed": lsposed, "total": monoicon + lsposed}
    print(f"MonoIcon: {monoicon} + LSPosed: {lsposed} = {stats['total']}")
    if token := os.getenv("TRAFFIC_TOKEN"):
        count = visitors(token)
        if count is not None:
            stats["visitors_14d"] = count
    DATA.write_text(json.dumps(stats, indent=2) + "\n", encoding="utf-8")
    Path("stats.svg").write_text(render(stats), encoding="utf-8")


if __name__ == "__main__":
    main()
