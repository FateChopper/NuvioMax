"""Run with python3 -B -m unittest discover -s tests from the site root."""
import importlib.util
import json
import shutil
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

HERE = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("builds", HERE.parent / "tools/builds.py")
builds = importlib.util.module_from_spec(spec)
spec.loader.exec_module(builds)


class ReleaseTest(unittest.TestCase):
    def setUp(self):
        work = tempfile.TemporaryDirectory(dir=HERE)
        self.addCleanup(work.cleanup)
        self.root = Path(work.name) / "web"
        self.release = Path(work.name) / "incoming"
        self.release.mkdir()
        (self.root / "site").mkdir(parents=True)
        self.old = "downloads/tv-pc-1"
        self.next = "downloads/tv-pc-2"
        (self.root / self.old).mkdir(parents=True)
        self.phone = {"id": "phone", "files": [], "source": "downloads/phone-1/source.zip"}
        files = []
        for device, name in [("mac", "old.dmg"), ("windows", "setup.exe"), ("windows", "windows.zip")]:
            path = f"{self.old}/{name}"
            files.append({"device": device, "file": path, "size": 3})
            (self.root / path).write_bytes(b"old")
        source = f"{self.old}/source.zip"
        (self.root / source).write_bytes(b"old source")
        old = {"id": "tv-pc", "source": source, "files": files,
               "problems": ["Windows: old", "Mac: keep", "keep"]}
        self.write("site", {"builds": [self.phone, old], "themes": ["unchanged"]})
        self.write("update", {"builds": [{"app": "phone"}, {"app": "tv", "code": 1}]})
        self.write("apps", {"files": {"windows": {"file": f"{self.old}/setup.exe"}}})
        for name in ["setup.exe", "windows.zip", "source.zip"]:
            (self.release / name).write_bytes(b"new")
        (self.release / "release-text.md").write_text("- **Work** in progress\n# What is new\n- Feature\n")
        self.write("update", {"builds": [{"app": "tv", "code": 2}]}, incoming=True)

    def write(self, name, contents, incoming=False):
        folder = self.release if incoming else self.root / "site"
        (folder / f"{name}.json").write_text(json.dumps(contents))

    def read(self, name):
        return json.loads((self.root / f"site/{name}.json").read_text())

    def snapshot(self):
        return {f.relative_to(self.root): f.read_bytes() for f in self.root.rglob("*") if f.is_file()}

    def publish(self, version="2"):
        args = ["builds.py", "tv-pc", version, str(self.release), "2026-01-10"]
        with patch.object(builds, "ROOT", self.root), patch.object(sys, "argv", args):
            builds.main()

    def test_copy_failure_preserves_same_version_files_and_feeds(self):
        before = self.snapshot()
        copy = shutil.copyfile

        def fail_source(src, dst):
            if src.name == "source.zip":
                raise OSError("out of space")
            return copy(src, dst)

        with patch.object(shutil, "copyfile", fail_source), self.assertRaisesRegex(OSError, "out of space"):
            self.publish(version="1")
        self.assertEqual(before, self.snapshot())
        self.assertFalse(list(self.root.glob(".release-*")))

    def test_malformed_update_cannot_publish_downloads_or_remove_old_files(self):
        before = self.snapshot()
        (self.release / "update.json").write_text("{")
        with self.assertRaises(json.JSONDecodeError):
            self.publish()
        self.assertEqual(before, self.snapshot())

    def test_short_copy_is_not_published(self):
        before = self.snapshot()

        def truncate(src, dst):
            dst.write_bytes(src.read_bytes()[:-1])

        with patch.object(shutil, "copyfile", truncate), self.assertRaisesRegex(OSError, "size changed"):
            self.publish()
        self.assertEqual(before, self.snapshot())

    def test_final_feed_failure_restores_replaced_files_and_removes_new_ones(self):
        before = self.snapshot()
        (self.release / "new.dmg").write_bytes(b"new")
        self.write("apps", {"files": {"windows": {"file": f"{self.old}/setup.exe"}}}, incoming=True)
        replace = Path.replace

        def fail_feed(src, dst):
            if src.name == "apps.json" and dst == self.root / "site/apps.json":
                raise OSError("could not publish")
            return replace(src, dst)

        with patch.object(Path, "replace", fail_feed), self.assertRaisesRegex(OSError, "could not publish"):
            self.publish(version="1")
        self.assertEqual(before, self.snapshot())

    def test_partial_build_retains_older_source_pinned_installers_and_other_apps(self):
        self.publish()
        site = self.read("site")
        latest, older, phone = site["builds"]
        self.assertEqual(["unchanged"], site["themes"])
        self.assertEqual(self.phone, phone)
        self.assertEqual("NUVIO MAX 2 for Windows", latest["name"])
        self.assertEqual(["Work in progress"], latest["problems"])
        self.assertEqual(["Download installer", "Portable folder"], [f["label"] for f in latest["files"]])
        self.assertEqual(["Mac: keep", "keep"], older["problems"])
        self.assertEqual("NUVIO MAX 1 for Mac", older["name"])
        self.assertEqual([{"app": "tv", "code": 2}, {"app": "phone"}], self.read("update")["builds"])
        for name in ["old.dmg", "source.zip", "setup.exe"]:
            self.assertTrue((self.root / self.old / name).is_file(), name)
        self.assertFalse((self.root / self.old / "windows.zip").exists())
        self.assertEqual(b"new", (self.root / latest["source"]).read_bytes())

        # A new feed can release the previously pinned file, even on a rerun.
        self.write("apps", {"files": {"windows": {"file": f"{self.next}/setup.exe"}}}, incoming=True)
        self.publish()
        self.assertFalse((self.root / self.old / "setup.exe").exists())
        self.assertEqual((self.release / "apps.json").read_bytes(), (self.root / "site/apps.json").read_bytes())
        self.assertEqual(site, self.read("site"))


if __name__ == "__main__":
    unittest.main()
