#!/usr/bin/env python3
"""Put the app's themes on the website.

    python3 tools/themes.py themes.json PICTURES

PICTURES holds <id>-home.png and <id>-settings.png for each theme. A theme
without both pictures is left as it is on the site. Needs ffmpeg with WebP.
Set "soon" on a theme in site.json while it is not in a build yet.
"""
import hashlib
import json
import subprocess
import sys
from pathlib import Path

SITE = Path(__file__).resolve().parent.parent / "site"
FONTS = {"App": "Geologica", "Glass": "Inter", "Rounded": "Rounded", "Plain": "Mplus",
         "Condensed": "Condensed", "Source": "Sans3", "Commissioner": "Commissioner"}
# The Nuvio theme follows the person's own colours, so it has no palette.
NUVIO = {"background": "#FF54406F", "ink": "#FFFFFFFF", "accent": "#FFFFD9B8", "onAccent": "#FF2B1633"}


def colour(argb):
    return "#" + argb[3:].lower()


def main():
    themes_file, pictures = Path(sys.argv[1]), Path(sys.argv[2])
    site_file = SITE / "site.json"
    site = json.loads(site_file.read_text())
    entries = {theme["id"]: theme for theme in site["themes"]}
    listed = json.loads(themes_file.read_text())["themes"]
    for theme in listed:
        shots = [pictures / f"{theme['id']}-{page}.png" for page in ("home", "settings")]
        if not all(shot.exists() for shot in shots):
            print("no pictures:", theme["id"])
            continue
        for shot in shots:
            subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", shot, "-vf", "scale=640:-2",
                            "-quality", "84", SITE / "themes" / f"{shot.stem}.webp"], check=True)
        before = entries.get(theme["id"], {})
        palette = theme["palettes"][0] if theme["palettes"] else NUVIO
        background = [palette["background"], palette.get("backgroundEnd")]
        entries[theme["id"]] = {
            "id": theme["id"],
            "name": theme["name"],
            "about": theme["description"],
            "background": [colour(each) for each in background if each],
            "ink": colour(palette["ink"]),
            "accent": colour(palette["accent"]),
            "onAccent": colour(palette["onAccent"]),
            "font": FONTS.get(theme["typeface"], "Geologica"),
            "corner": theme["corners"]["button"],
            # Changes with the pictures, so browsers fetch the new ones.
            "version": hashlib.sha256(b"".join(shot.read_bytes() for shot in shots)).hexdigest()[:8],
        }
        if soon := before.get("soon"):
            entries[theme["id"]]["soon"] = soon
        print("updated:", theme["id"])
    site["themes"] = [entries[each["id"]] for each in listed if each["id"] in entries]
    site_file.write_text(json.dumps(site, indent=2, ensure_ascii=False) + "\n")


main()
