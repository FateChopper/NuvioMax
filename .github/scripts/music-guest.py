"""Navigate only the blank, offline emulator account. Never enter credentials or open a track."""
import re
import subprocess
import time
import sys
from pathlib import Path
from xml.etree import ElementTree

def device(*args):
    return subprocess.check_output(["adb", *args], timeout=30)

def snapshot():
    # During a Compose transition uiautomator can report success without writing a tree.
    # Never read the stale controls of the previous screen.
    path = "/sdcard/nuvio.xml"
    for _ in range(6):
        try:
            device("shell", "rm", "-f", path)
            device("shell", "uiautomator", "dump", path)
            xml = device("exec-out", "cat", path)
            nodes = ElementTree.fromstring(xml)
            break
        except (ElementTree.ParseError, subprocess.SubprocessError) as error:
            print("Waiting for an updated accessibility tree", error)
            time.sleep(2)
    else:
        capture("missing-tree")
        raise SystemExit("Android could not inspect the current window")
    buttons = {}
    for node in nodes.iter("node"):
        if node.get("package") != "com.nuviomax.mobile.preview":
            continue
        coords = list(map(int, re.findall(r"\d+", node.get("bounds", ""))))
        if len(coords) != 4:
            continue
        x1, y1, x2, y2 = coords
        if x1 >= x2 or y1 >= y2:
            continue
        if node.get("class") == "android.widget.EditText":
            buttons.setdefault("Edit field", (str((x1+x2)//2), str((y1+y2)//2)))
        for key in ("text", "content-desc"):
            label = node.get(key, "").strip()
            if label and (key == "content-desc" or label not in buttons):
                buttons[label] = (str((x1+x2)//2), str((y1+y2)//2))
    return buttons

def capture(label):
    Path("results", label + ".png").write_bytes(device("exec-out", "screencap", "-p"))


def tap(buttons, label):
    print("Opening", label, flush=True)
    device("shell", "input", "tap", *buttons[label])
    time.sleep(4)

def create_profile(buttons):
    field = "Profile name" if "Profile name" in buttons else "Edit field"
    tap(buttons, field)
    for letter in "Smoke":
        device("shell", "input", "text", letter)
        time.sleep(0.35)
    time.sleep(2)
    if b"mInputShown=true" in device("shell", "dumpsys", "input_method"):
        device("shell", "input", "keyevent", "KEYCODE_BACK")
        time.sleep(2)
    for _ in range(4):
        fields = snapshot()
        if "Create profile" in fields:
            tap(fields, "Create profile")
            time.sleep(6)
            return
        device("shell", "input", "swipe", "310", "1120", "310", "390", "380")
        time.sleep(2)
    capture("profile-editor")
    raise SystemExit("Create profile did not appear")

def check_discover(label):
    for _ in range(4):
        controls = snapshot()
        if label == "discover-unfolded" and {"Which hand do you use?", "Done"} <= controls.keys():
            capture("first-unfold")
            tap(controls, "Done")
            continue
        if "Search songs, artists and albums" in controls and "Connect TorBox" in controls:
            print("Reached", label, "with search and TorBox setup visible", flush=True)
            capture(label)
            return
        time.sleep(2)
    print("Visible controls", list(controls)[:36], flush=True)
    capture("missing-" + label)
    raise SystemExit("Discover controls did not appear in " + label)

def measure_music(buttons, motion):
    # Compare identical transitions on a single software-rendered device. Avoid
    # counting onboarding, first layout, or the long idle time between screen dumps.
    build = "prior" if "--prior" in sys.argv else "current"
    phase = build + ("-motion" if motion else "-reduced")
    device("shell", "settings", "put", "global", "animator_duration_scale", "1" if motion else "0")
    time.sleep(2)
    package = "com.nuviomax.mobile.preview"
    # Resolve each button from its own screen and warm up both destinations.
    # This avoids measuring a cold layout or a series of idle accessibility scans.
    home = buttons["Home"]
    tap(buttons, "Home")
    buttons = snapshot()
    media = buttons["Media"]
    tap(buttons, "Media")
    device("shell", "dumpsys", "gfxinfo", package, "reset")
    for _ in range(3):
        for _ in range(4):
            device("shell", "input", "tap", *home)
            time.sleep(1.7)
            device("shell", "input", "tap", *media)
            time.sleep(1.7)
        buttons = snapshot()
        if not {"Music", "Add source", "Connect TorBox"} <= buttons.keys():
            capture("missing-media-" + phase)
            raise SystemExit("Media controls disappeared during navigation")
    report = device("shell", "dumpsys", "gfxinfo", package).decode(errors="replace")
    Path("results", phase + "-frames.txt").write_text(report)
    for line in report.splitlines():
        if line.strip().startswith(("Total frames rendered:", "Janky frames:", "50th percentile:", "90th percentile:", "95th percentile:")):
            print("Navigation", phase, line.strip(), flush=True)
    return buttons

def main():
    visited = set()
    for i in range(16):
        buttons = snapshot()
        print("Visible controls", list(buttons)[:28], flush=True)
        if {"Music", "Connect TorBox", "Add source"} <= buttons.keys():
            print("Music controls available on the guest profile", flush=True)
            buttons = measure_music(buttons, motion=False)
            buttons = measure_music(buttons, motion=True)
            device("shell", "settings", "put", "global", "animator_duration_scale", "0")
            if "--prior" in sys.argv:
                capture("prior-music")
                return
            capture("music")
            if "Discover" not in buttons:
                raise SystemExit("Discover is missing from the Music navigation")
            tap(buttons, "Discover")
            check_discover("discover")
            # Exercise the wide Music layout only on the Mesa runner, after onboarding.
            if device("shell", "getprop", "ro.build.version.sdk").strip() == b"35":
                device("shell", "wm", "size", "968x1050")
                time.sleep(6)
                check_discover("discover-unfolded")
                device("shell", "wm", "size", "reset")
                time.sleep(6)
                check_discover("discover-refolded")
            # Verify that leaving Music for Library and back keeps the same shelf.
            tap(snapshot(), "Library")
            library = snapshot()
            if "Media" not in library or "Search songs, artists and albums" in library:
                raise SystemExit("Library did not open")
            capture("library")
            tap(library, "Media")
            check_discover("discover-after-library")
            return
        if "Music" in buttons and ("Audiobooks" in buttons or "Podcasts" in buttons):
            if "Music" not in visited:
                tap(buttons, "Music")
                visited.add("Music")
            else:
                time.sleep(2)
            continue
        if "Add profile" in visited and "Create profile" not in visited and (
            "Profile name" in buttons or "Edit field" in buttons
        ):
            create_profile(buttons)
            visited.add("Create profile")
            continue
        options = ["Continue without account", "Done", "Skip", "Not now", "Media", "More", "Music"]
        if "Who's watching?" in buttons or "Manage profiles" in buttons:
            options[:0] = ["Smoke", "Me", "Add profile"]
        options[:0] = [name for name in buttons if name.lower().startswith("start with ")]
        action = next((name for name in options if name in buttons and name not in visited), None)
        capture("step-" + str(i))
        if not action:
            if "Wait" in visited:
                raise SystemExit("Expected an offline navigation control")
            visited.add("Wait")
            time.sleep(6)
            continue
        visited.discard("Wait")
        visited.add(action)
        tap(buttons, action)
    capture("missing-music")
    raise SystemExit("Music source shortcuts did not appear")

if __name__ == "__main__":
    main()
