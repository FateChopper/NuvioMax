#!/usr/bin/env python3
"""Put a build's files on the website, in place of the build before it.

A device the new build has no file for keeps its older one, with that
version's source code.

    python3 tools/builds.py phone|tv-pc VERSION FOLDER [DATE]

FOLDER holds the app files, one zip with "source" in its name, and
release-text.md, whose list items before "What is new" are shown as the
known problems.
The entries of an update.json in it go into site/update.json,
and an apps.json becomes site/apps.json.
"""
import json
import os
import re
import shutil
import sys
from contextlib import ExitStack
from datetime import date
from pathlib import Path
from tempfile import TemporaryDirectory

ROOT = Path(__file__).resolve().parent.parent
LIMIT = 100 * 1024 * 1024  # GitHub refuses larger files.
NAMES = {"mobile": "mobile", "tv": "Android TV", "windows": "Windows", "mac": "Mac", "linux": "Linux"}


def title(version, files):
    names = [name for key, name in NAMES.items() if any(each["device"] == key for each in files)]
    listed = "TV and PC" if len(names) == 4 else " and ".join([", ".join(names[:-1]), names[-1]] if names[1:] else names)
    return f"NUVIO MAX {version} for {listed}"


def what_is_left(build, devices):
    """An older build without the files for these devices, or None."""
    files = [each for each in build["files"] if each["device"] not in devices]
    if not files:
        return None
    # A problem that starts with a device's name is only about that device.
    gone = tuple(NAMES[key] + ":" for key in devices)
    version = Path(build["source"]).parent.name.removeprefix(build["id"] + "-")
    return build | {"name": title(version, files), "files": files,
                    "problems": [each for each in build["problems"] if not each.startswith(gone)]}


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


def install(staged, paths):
    """Replace each file atomically and undo earlier replacements if a later one fails."""
    with ExitStack() as rollback:
        for index, name in enumerate(paths):
            target = ROOT / name
            target.parent.mkdir(parents=True, exist_ok=True)
            if target.exists():
                backup = staged / f"previous-{index}"
                try:
                    os.link(target, backup)
                except OSError:
                    # Some checkout filesystems do not support hard links.
                    shutil.copy2(target, backup)
                rollback.callback(backup.replace, target)
            else:
                rollback.callback(target.unlink, missing_ok=True)
            (staged / name).replace(target)
        rollback.pop_all()


def main():
    kind, version, folder = sys.argv[1], sys.argv[2], Path(sys.argv[3])
    if kind not in ("phone", "tv-pc") or Path(version).name != version or not version:
        sys.exit("needs phone or tv-pc and a version without path separators")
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
    text = re.split(r"^(?:\*\*|#+ )?(?:What is new|New in )", (folder / "release-text.md").read_text(), flags=re.M)[0]
    problems = [re.sub(r"\*\*|`", "", line) for line in re.findall(r"^- (.+)$", text, re.M)]

    # Installers first, then other files.
    files.sort(key=lambda each: "installer" not in each["label"])
    site_file = ROOT / "site/site.json"
    site = json.loads(site_file.read_text())
    devices = {each["device"] for each in files}
    older = [each for each in site["builds"] if each["id"] == kind and not each["source"].startswith(place + "/")]
    older = [left for each in older if (left := what_is_left(each, devices))]
    build = {"id": kind, "name": title(version, files), "date": day, "files": files,
             "problems": problems, "source": f"{place}/{source.name}"}
    site["builds"] = [build, *older] + [each for each in site["builds"] if each["id"] != kind]
    feeds = {"site/site.json": site}
    if (folder / "update.json").exists():
        # The phone and TV apps read the same file, so the other app's entries stay.
        update_file = ROOT / "site/update.json"
        update = json.loads((folder / "update.json").read_text())
        apps = {each["app"] for each in update["builds"]}
        before = json.loads(update_file.read_text())["builds"] if update_file.exists() else []
        update["builds"] += [each for each in before if each["app"] not in apps]
        feeds["site/update.json"] = update

    downloads = {each["file"]: each["size"] for each in files}
    downloads[build["source"]] = source.stat().st_size
    keep = set(downloads)
    for each in older:
        keep.add(each["source"])
        keep.update(one["file"] for one in each["files"])
    # Stage on the same filesystem for atomic renames. A failed copy or bad feed
    # must leave every current download, including a same-version rebuild, intact.
    with TemporaryDirectory(dir=ROOT, prefix=".release-") as temp:
        staged = Path(temp)
        (staged / "site").mkdir()
        for name, contents in feeds.items():
            (staged / name).write_text(json.dumps(contents, indent=2, ensure_ascii=False) + "\n")
        # The apps update from the files in apps.json, so those stay until it names newer ones.
        apps_file = "site/apps.json"
        feed = ROOT / apps_file
        paths = [*downloads, *feeds]
        if (folder / "apps.json").exists():
            feed = staged / apps_file
            shutil.copyfile(folder / "apps.json", feed)
            paths.append(apps_file)
        keep |= {each["file"] for each in json.loads(feed.read_text())["files"].values()}
        (staged / place).mkdir(parents=True)
        for name, size in downloads.items():
            shutil.copyfile(folder / Path(name).name, staged / name)
            if (staged / name).stat().st_size != size:
                raise OSError(f"file size changed while staging {name}")
        install(staged, paths)

    for old in (ROOT / "downloads").glob(f"{kind}-*/*"):
        if old.is_file() and old.relative_to(ROOT).as_posix() not in keep:
            old.unlink()
    print(f"{build['name']}: {len(files)} files, {len(problems)} known problems")


if __name__ == "__main__":
    main()
