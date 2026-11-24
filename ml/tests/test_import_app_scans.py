"""Which game an imported app scan belongs to (scripts/import_app_scans.py). Invented files only.
Run: cd ml && uv run python -m unittest discover -s tests"""
import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

ML = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ML / "scripts"))
import import_app_scans as imp  # noqa: E402

PICTURES, DOCUMENTS = "Pictures/Scan7 Training", "Documents/Scan7 Training"
VENG, SKYJO, FLIP7, BARE = (f"scan7_20270101_18000{i}_000" for i in range(4))


class ImportTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.src, self.data = Path(tmp.name) / "src", Path(tmp.name) / "data"
        self.data.mkdir()
        (self.data / "manifest.csv").write_text("path,source,notes\n")
        # Nothing outside the temporary folder: no split planning on real data, no Label Studio, no checks.
        for target, value in {"DATA": self.data, "RAW": self.data / "app_scans", "LEFT_OUT": self.data / "left_out.csv"}.items():
            self.patch(imp, target, value)
        self.patch(imp, "plan_splits", lambda game, images: {})
        self.patch(imp, "run_check", lambda games: 0)
        self.patch(imp, "upload_reviews", lambda images, review_all=False: None)
        self.run_calls = self.patch(imp.subprocess, "run", mock.Mock())

    def patch(self, obj, name, value):
        p = mock.patch.object(obj, name, value)
        self.addCleanup(p.stop)
        return p.start()

    def write(self, folder, name, text):
        (self.src / folder).mkdir(parents=True, exist_ok=True)
        (self.src / folder / name).write_text(text)

    def scan(self, stem, model, photos=PICTURES, sidecars=DOCUMENTS):
        self.write(photos, stem + ".jpg", "jpeg")
        self.write(sidecars, stem + ".json", json.dumps({"model_version": model}))

    def run_import(self, *args):
        with mock.patch.object(sys, "argv", ["import_app_scans.py", *args]), mock.patch("builtins.print"):
            return imp.main()

    def imported(self):
        return {str(p.relative_to(self.data)) for p in self.data.rglob("scan7_*")}

    def test_sidecars_in_another_folder_tell_the_game(self):
        self.scan(VENG, "veng4@800")
        self.scan(SKYJO, "skyjo_v1")
        self.scan(FLIP7, "ft_v5@800")
        self.run_import("--from-dir", str(self.src))
        self.assertEqual(self.imported(), {
            *(f"app_scans_vengeance/20270101/{VENG}.{e}" for e in ("jpg", "json")),
            *(f"app_scans_skyjo/20270101/{SKYJO}.{e}" for e in ("jpg", "json")),
            *(f"app_scans/{FLIP7}.{e}" for e in ("jpg", "json")),
        })

    def test_sidecars_next_to_the_photos(self):
        self.scan(VENG, "veng4@800", photos="x", sidecars="x")
        self.run_import("--from-dir", str(self.src))
        self.assertEqual(self.imported(), {f"app_scans_vengeance/20270101/{VENG}.{e}" for e in ("jpg", "json")})

    def test_no_sidecar_at_all_is_flip7(self):
        self.write(PICTURES, BARE + ".jpg", "jpeg")
        self.run_import("--from-dir", str(self.src))
        self.assertEqual(self.imported(), {f"app_scans/{BARE}.jpg"})

    def pulls(self, documents):
        """Pictures come, with [documents] as the second pull's answer."""
        def adb(cmd, **_):
            if cmd[4] == imp.PHONE_DIRS[0]:
                (Path(cmd[5]) / f"{VENG}.jpg").write_text("jpeg")
                return subprocess.CompletedProcess(cmd, 0, "", "")
            return documents

        self.patch(imp, "phone_serial", lambda: "phone")
        self.run_calls.side_effect = adb

    def test_a_failed_pull_imports_nothing(self):
        for out, err in (("", "adb: error: device offline"), ("adb: error: failed to copy", "")):
            self.pulls(subprocess.CompletedProcess([], 1, out, err))
            with self.assertRaises(SystemExit) as e:
                self.run_import()
            self.assertIn("nothing imported", str(e.exception))
            self.assertEqual(self.imported(), set())

    def test_a_folder_the_phone_does_not_have_is_no_failure(self):
        self.pulls(subprocess.CompletedProcess([], 1, "", f"adb: error: remote object '{imp.PHONE_DIRS[1]}' does not exist"))
        with tempfile.TemporaryDirectory() as d:
            imp.pull_from_phone(Path(d))
            self.assertTrue((Path(d) / f"{VENG}.jpg").exists())


if __name__ == "__main__":
    unittest.main()
