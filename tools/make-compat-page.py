#!/usr/bin/env python3
"""Makes docs/compatibility.md from data/compat.ini, Porpoise's compatibility
list (the same file Porpoise downloads and shows in a game's Auto Boost).

    python3 tools/make-compat-page.py
"""
import configparser
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent.parent
REPO = "https://github.com/elripalda/Porpoise-Dolphin-Emulator-for-PS5"
STATUS = {
    "perfect": ("Perfect", 0),
    "playable": ("Playable", 1),
    "issues": ("Has issues", 2),
    "slow": ("Runs slow", 3),
    "broken": ("Doesn't work", 4),
}


def main():
    ini = configparser.ConfigParser(interpolation=None, comment_prefixes=("#", ";"))
    ini.optionxform = str
    ini.read(ROOT / "data" / "compat.ini", encoding="utf-8")
    games = []
    for gid in ini.sections():
        s = ini[gid]
        status = s.get("status", "").strip().lower()
        if not status:
            continue
        label, order = STATUS.get(status, (status, 9))
        games.append((order, s.get("title", gid), gid, label, s))
    games.sort(key=lambda g: (g[0], g[1].lower()))

    out = [
        "# Porpoise compatibility list",
        "",
        "How GameCube and Wii games run in Porpoise on PS5, from players' reports. "
        "Porpoise shows the same note at the top of a game's Auto Boost settings.",
        "",
        "A three-character ID covers every region of a game. To add or correct a game, "
        f"open an [issue]({REPO}/issues) or use Report This Game in Porpoise.",
        "",
        "Made from `data/compat.ini` by `tools/make-compat-page.py`; edit that file, not this page.",
        "",
        "| Game | ID | Status | Notes | Checked on | Issue |",
        "|---|---|---|---|---|---|",
    ]
    for _, title, gid, label, s in games:
        issue = s.get("issue", "").strip()
        link = f"[#{issue}]({REPO}/issues/{issue})" if issue else ""
        note = s.get("note", "").replace("|", "\\|")
        out.append(f"| {title} | {gid} | {label} | {note} | {s.get('tested', '')} | {link} |")
    out.append("")
    counts = {}
    for g in games:
        counts[g[3]] = counts.get(g[3], 0) + 1
    out.append(f"{len(games)} games: " + ", ".join(f"{n} {k.lower()}" for k, n in counts.items()) + ".")
    out.append("")
    dest = ROOT / "docs" / "compatibility.md"
    dest.parent.mkdir(exist_ok=True)
    dest.write_text("\n".join(out), encoding="utf-8")
    print(f"wrote {dest.relative_to(ROOT)} ({len(games)} games)")


if __name__ == "__main__":
    main()
