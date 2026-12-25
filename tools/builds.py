#!/usr/bin/env python3
"""Put a build's files on the website, in place of the build before it.

    python3 tools/builds.py phone|tv-pc VERSION FOLDER [DATE]

FOLDER holds the app files, one zip with "source" in its name, and
release-text.md, whose list items before "What is new" are shown as the
known problems.
The entries of an update.json in it go into site/update.json.
"""
import json
import re
import shutil
import sys
from datetime import date
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
LIMIT = 100 * 1024 * 1024  # GitHub refuses larger files.
TITLES = {"phone": "NUVIO MAX {} for mobile", "tv-pc": "NUVIO MAX {} for TV and PC"}


def device(name):
    """The row on the site a file belongs to, and its button."""
    name = name.lower()
    if name.endswith(".apk"):
        return ("tv", "Download") if "tv" in name else ("mobile", "Download")
    if name.endswith(".appimage"):
        return "linux", "Download"
    if name.endswith(".exe"):
        return "windows", "Download installer"
    if name.endswith(".zip") and "windows" in name:
        return "windows", "Portable folder"
    if name.endswith(".dmg"):
        return "mac", "Download"
    return None


def main():
    kind, version, folder = sys.argv[1], sys.argv[2], Path(sys.argv[3])
    day = sys.argv[4] if len(sys.argv) > 4 else date.today().isoformat()
    place = f"downloads/{kind}-{version}"
    files, source = [], None
    for path in sorted(folder.iterdir()):
        size = path.stat().st_size
        if "source" in path.name and path.suffix == ".zip":
            source = path
        elif fits := device(path.name):
            if size > LIMIT:
                print(f"too large for the site, left out: {path.name}")
                continue
            files.append({"device": fits[0], "label": fits[1], "file": f"{place}/{path.name}", "size": size})
    if not files or not source or source.stat().st_size > LIMIT:
        sys.exit("needs at least one app file and its source zip")
    # What is new isn't a problem, so that part of the text stays out.
    text = re.split(r"^\*\*What is new|^#+ What is new", (folder / "release-text.md").read_text(), flags=re.M)[0]
    problems = [re.sub(r"\*\*|`", "", line) for line in re.findall(r"^- (.+)$", text, re.M)]

    # Installers first, then other files.
    files.sort(key=lambda each: "installer" not in each["label"])
    for old in (ROOT / "downloads").glob(f"{kind}-*"):
        shutil.rmtree(old)
    target = ROOT / place
    target.mkdir(parents=True)
    for name in [Path(each["file"]).name for each in files] + [source.name]:
        shutil.copyfile(folder / name, target / name)

    site_file = ROOT / "site/site.json"
    site = json.loads(site_file.read_text())
    build = {"id": kind, "name": TITLES[kind].format(version), "date": day, "files": files,
             "problems": problems, "source": f"{place}/{source.name}"}
    site["builds"] = [build] + [each for each in site.get("builds", []) if each["id"] != kind]
    site_file.write_text(json.dumps(site, indent=2, ensure_ascii=False) + "\n")
    if (folder / "update.json").exists():
        # The phone and TV apps read the same file, so the other app's entries stay.
        update_file = ROOT / "site/update.json"
        update = json.loads((folder / "update.json").read_text())
        apps = {each["app"] for each in update["builds"]}
        before = json.loads(update_file.read_text())["builds"] if update_file.exists() else []
        update["builds"] += [each for each in before if each["app"] not in apps]
        update_file.write_text(json.dumps(update, indent=2, ensure_ascii=False) + "\n")
    print(f"{build['name']}: {len(files)} files, {len(problems)} known problems")


main()
