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
            if label:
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
            time.sleep(3)
            capture("after-profile")
            return
        device("shell", "input", "swipe", "310", "1120", "310", "390", "380")
        time.sleep(2)
    capture("profile-editor")
    raise SystemExit("Create profile did not appear")

def main():
    visited = set()
    for i in range(12):
        buttons = snapshot()
        print("Visible controls", list(buttons)[:28], flush=True)
        if "Music" in buttons and ("Audiobooks" in buttons or "Podcasts" in buttons):
            tap(buttons, "Music")
            capture("music")
            shortcuts = snapshot()
            print("Music controls", list(shortcuts)[:28])
            if "Connect TorBox" not in shortcuts or "Add source" not in shortcuts:
                raise SystemExit("Missing music source shortcuts")
            return
        if "Add profile" in visited and "Create profile" not in visited and (
            "Profile name" in buttons or "Edit field" in buttons
        ):
            create_profile(buttons)
            visited.add("Create profile")
            continue
        options = ["Continue without account", "Done", "Smoke", "Me", "Add profile",
                   "Skip", "Not now", "Media", "More", "Music"]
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
    raise SystemExit("Music did not appear")

if __name__ == "__main__":
    main()
