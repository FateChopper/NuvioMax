#!/usr/bin/env python3
"""Put pictures of the app on the website, in a small and a full size.

    python3 tools/pictures.py FOLDER NAME=WIDTH...

Turns FOLDER/NAME.png into site/NAME.webp, WIDTH pixels wide, and
site/NAME-full.webp in its own size. index.html offers both, so a sharp
screen gets the full one. Needs ffmpeg with WebP.
"""
import subprocess
import sys
from pathlib import Path

SITE = Path(__file__).resolve().parent.parent / "site"


def shrink(source, target, width=None):
    scale = ["-vf", f"scale={width}:-2:flags=lanczos"] if width else []
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", source, *scale, "-quality", "86", target], check=True)


def both(source, folder, width):
    shrink(source, folder / f"{source.stem}.webp", width)
    shrink(source, folder / f"{source.stem}-full.webp")


if __name__ == "__main__":
    for each in sys.argv[2:]:
        name, width = each.split("=")
        both(Path(sys.argv[1]) / f"{name}.png", SITE, width)
        print("updated:", name)
