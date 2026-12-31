"""Navigate only the blank, offline emulator account. Never enter credentials or open a track."""
import re
import subprocess
import time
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

def main():
    visited = set()
    for i in range(16):
        buttons = snapshot()
        print("Visible controls", list(buttons)[:28], flush=True)
        if {"Music", "Connect TorBox", "Add source"} <= buttons.keys():
            print("Music controls available on the guest profile", flush=True)
            capture("music")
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
