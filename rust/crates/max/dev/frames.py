#!/usr/bin/env python3
"""Presses keys in the Linux app and says how its frames did, to compare one version with another.

    python3 frames.py APP HOME_FOLDER [--tv] [--size 1920x1080] [--keys "Right*20 Down*8"] [--every 0.12] [--picture OUT.png] [--passes]

HOME_FOLDER is what NUVIO_MAX_HOME names. It needs Xvfb, openbox and xdotool, and an add-on such as addon.py that is in
HOME_FOLDER already. Without a graphics card the pictures are drawn by the processor, so only the work of the app's own
thread (worked) says something about a real device, and only as a comparison. With --passes it also says how many pictures
a frame draws aside before the window, and how many windows full of dots they hold: on a TV these are what makes frames late.
"""
import argparse
import json
import math
import os
import subprocess
import tempfile
from pathlib import Path
import time


def share(values, part):
    values = sorted(values)
    return values[min(len(values) - 1, int(len(values) * part))] / 1000 if values else 0


def passes_library():
    """The counter in passes.c, built for this computer."""
    library = Path(tempfile.gettempdir()) / "nuvio-max-passes.so"
    subprocess.run(["cc", "-shared", "-fPIC", "-O1", "-o", library, Path(__file__).with_name("passes.c"), "-ldl"], check=True)
    return str(library)


def lines_of(file):
    """The whole lines of three numbers in what the app writes while it runs."""
    return [tuple(map(int, line.split())) for line in open(file) if line.count(" ") == 2 and line.endswith("\n")]


def main():
    asks = argparse.ArgumentParser()
    asks.add_argument("app")
    asks.add_argument("home")
    asks.add_argument("--tv", action="store_true")
    asks.add_argument("--size", default="1920x1080")
    asks.add_argument("--keys", default="Right*20 Down*8 Up*8 Left*20")
    asks.add_argument("--every", type=float, default=0.12)
    asks.add_argument("--wait", type=float, default=8, help="seconds until the first key")
    asks.add_argument("--display", default="77")
    asks.add_argument("--openbox", help="a configuration for it, such as one without window frames")
    asks.add_argument("--picture")
    asks.add_argument("--log")
    asks.add_argument("--theme", help="such as handheld/White, instead of the one in HOME_FOLDER")
    asks.add_argument("--passes", action="store_true")
    asks.add_argument("--perf", help="file for `perf record` while the keys are pressed")
    asked = asks.parse_args()
    display = f":{asked.display}"
    frames = tempfile.mktemp()
    env = os.environ | {"DISPLAY": display, "LIBGL_ALWAYS_SOFTWARE": "1", "NUVIO_MAX_HOME": os.path.abspath(asked.home), "NUVIO_MAX_FRAMES": frames,
                        "LP_NUM_THREADS": "2"}
    passes = tempfile.mktemp()
    counted = env | {"PASSES": passes, "LD_PRELOAD": passes_library()} if asked.passes else env
    if asked.theme:
        kept = Path(asked.home) / "nuvio-max.json"
        data = json.loads(kept.read_text())
        data.setdefault("settings", {})["theme"] = asked.theme
        kept.write_text(json.dumps(data))
    quiet = {"stdout": subprocess.DEVNULL, "stderr": subprocess.DEVNULL}
    started = [subprocess.Popen(["Xvfb", display, "-screen", "0", f"{asked.size}x24"], **quiet)]
    try:
        time.sleep(1)
        started.append(subprocess.Popen(["openbox", *(["--config-file", asked.openbox] if asked.openbox else [])], env=env, **quiet))
        log = open(asked.log or os.devnull, "w")
        app = subprocess.Popen([asked.app, *(["--tv"] if asked.tv else [])], env=counted, stdout=log, stderr=log)
        started.append(app)
        time.sleep(3)
        found = subprocess.run(["xdotool", "search", "--pid", str(app.pid)], env=env, capture_output=True, text=True).stdout.split()
        for window in found[-1:]:
            subprocess.run(["xdotool", "windowmove", window, "0", "0", "windowsize", window, *asked.size.split("x")], env=env)
        time.sleep(max(0, asked.wait - 3))
        perf = asked.perf and subprocess.Popen(["perf", "record", "-q", "-F", "1999", "--call-graph", "dwarf,24576", "-t", str(app.pid), "-o", asked.perf], **quiet)
        parts = []
        for key in asked.keys.split():
            name, _, times = key.partition("*")
            began = time.monotonic_ns() // 1000
            for _ in range(int(times or 1)):
                if name.startswith("wait"):
                    time.sleep(1)
                    continue
                subprocess.run(["xdotool", "key", name], env=env, check=True)
                time.sleep(asked.every)
            parts.append((key, began, time.monotonic_ns() // 1000))
        if perf:
            perf.send_signal(2)
            perf.wait()
        if asked.picture:
            subprocess.run(["import", "-window", "root", asked.picture], env=env, check=True)
        lines = lines_of(frames)
        aside = lines_of(passes) if asked.passes else []
        whole = math.prod(map(int, asked.size.split("x")))
        begins = [line for line in lines if line[0] < parts[0][1]]
        print(f"{'':16}{'frames':>8}{'worked, ms: half':>18}{'95 %':>8}{'most':>8}{'in all':>9}" + (f"{'aside':>9}{'windows':>9}" if aside else ""))
        for name, began, ended in [("start", 0, begins[-1][0] + 1 if begins else 0), *parts]:
            took = [worked for done, _, worked in lines if began <= done < ended]
            if took:
                print(f"{name:16}{len(took):8}{share(took, 0.5):18.1f}{share(took, 0.95):8.1f}{max(took) / 1000:8.1f}{sum(took) / 1000:9.0f}", end="")
            drawn = [(pictures, dots) for done, pictures, dots in aside if began <= done < ended]
            if drawn:
                print(f"{sum(p for p, _ in drawn) / len(drawn):9.2f}{sum(d for _, d in drawn) / whole / len(drawn):9.2f}", end="")
            print()
    finally:
        for process in reversed(started):
            process.terminate()
        for process in started:
            process.wait()


if __name__ == "__main__":
    main()
