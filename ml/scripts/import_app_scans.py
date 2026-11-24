"""Import "Save scans for training" frames from the phone into the real-photo dataset.

    uv run python scripts/import_app_scans.py                  # pull from the connected phone (adb)
    uv run python scripts/import_app_scans.py --from-dir ~/Downloads/scans   # or a folder / unzipped export
    uv run python scripts/import_app_scans.py --no-prelabel    # skip model pre-labels

Steps:
1. Copy new scan7_*.jpg (+ .json sidecars) into data/app_scans/ (raw archive, never edited). Scans of
   the other games (sidecar model_version: veng… / skyjo…) go to data/app_scans_vengeance/<day>/ or
   data/app_scans_skyjo/<day>/ instead and never into the Flip 7 set.
2. Split new scans by game night (scripts/splits.py: the whole night goes to train or test and follows
   images that are already there) into data/real_photos/train and data/real_photos/test as app_<name>.jpg,
   and append them to data/manifest.csv. A scan that can't be placed safely (no usable time, or a possible
   twin in the other split) stays only in the raw archive and is listed in data/left_out.csv. For the other
   games the planned split is printed; their datasets are built by hand with the same rule (splits.py plan).
3. Sync the Label Studio projects (Label Studio must be running: ml/labeling/start.sh).
4. Compare the app's detections with the cards the user confirmed (ml/labeling/app_scans.py):
   train: exact match -> accepted as the annotation automatically; otherwise a pre-label with
   relabelled boxes and a hint ("Missing: 07 - draw the box(es)", "Remove: 12 ...").
   test: never the model's boxes - only a hint listing the confirmed cards.
5. Check that no table is in both splits (scripts/check_splits.py); the import exits non-zero if one is.
"""
import argparse
import csv
import json
from collections import Counter
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import splits  # noqa: E402

ML = Path(__file__).resolve().parent.parent
DATA = ML / "data"
RAW = DATA / "app_scans"
ADB = Path.home() / "Library/Android/sdk/platform-tools/adb"
PHONE_DIRS = ["/sdcard/Pictures/Scan7 Training", "/sdcard/Documents/Scan7 Training"]
LEFT_OUT = DATA / "left_out.csv"  # local, like manifest.csv


def phone_serial() -> str:
    out = subprocess.run([str(ADB), "devices"], capture_output=True, text=True, check=True).stdout
    devices = [l.split()[0] for l in out.splitlines()[1:] if l.strip().endswith("device")]
    # Emulators: local "emulator-55xx" and the mini emulators tunneled as "localhost:556x".
    phones = [d for d in devices if not d.startswith(("emulator-", "localhost:", "127.0.0.1:"))]
    if not phones:
        sys.exit("No phone found via adb. Turn on Wireless debugging on the phone (same Wi-Fi) and retry, "
                 "or export the 'Scan7 Training' folder and use --from-dir.")
    # The same phone can show up twice (ip:port and mDNS name); any entry works.
    return phones[0]


def pull_from_phone(dest: Path) -> None:
    serial = phone_serial()
    for remote in PHONE_DIRS:
        res = subprocess.run([str(ADB), "-s", serial, "pull", remote, str(dest)], capture_output=True, text=True)
        out = (res.stderr + res.stdout).strip()
        if res.returncode != 0 and "does not exist" not in out:
            # Photos without their sidecars would count as Flip 7: nothing is imported.
            sys.exit(f"adb pull {remote} failed, nothing imported: {out}")


def upload_reviews(images: list[Path], review_all: bool = False) -> None:
    """Annotations / pre-labels / hints in Label Studio for newly imported app scans."""
    sys.path.insert(0, str(ML / "labeling"))
    from app_scans import load_sidecar, reconcile, review_all_hint, test_hint, to_ls_results
    from lsutil import FROM_NAME, HINT_NAME, LS, PROJECTS, TO_NAME, task_image_relpath

    ls = LS()
    counts = Counter()
    for split in ("train", "test"):
        p = ls.project_by_title(PROJECTS[split][0])
        tasks = {Path(task_image_relpath(t)).stem: t for t in ls.tasks(p["id"])}
        for img in images:
            if img.parent.name != split:
                continue
            task = tasks.get(img.stem)
            sidecar = RAW / (img.stem.removeprefix("app_") + ".json")
            if task is None or not sidecar.exists():
                counts["no task/sidecar"] += 1
                continue
            meta = json.loads(sidecar.read_text())
            w, h = meta["image"]["width"], meta["image"]["height"]
            boxes, truth = load_sidecar(sidecar)
            if split == "test":
                res = to_ls_results([], test_hint(truth), w, h, FROM_NAME, TO_NAME, HINT_NAME)
                ls.post("/api/predictions", {"task": task["id"], "result": res, "model_version": "app-hint"})
                counts["test hint"] += 1
                continue
            if review_all:
                res = to_ls_results(boxes, review_all_hint(boxes, truth), w, h, FROM_NAME, TO_NAME, HINT_NAME)
                ls.post("/api/predictions", {"task": task["id"], "result": res, "model_version": "app-scan"})
                counts["to review"] += 1
                continue
            review = reconcile(boxes, truth)
            res = to_ls_results(review.boxes, review.hint, w, h, FROM_NAME, TO_NAME, HINT_NAME)
            if review.auto_accept:
                ls.post(f"/api/tasks/{task['id']}/annotations", {"result": res})
            else:
                ls.post("/api/predictions", {"task": task["id"], "result": res, "model_version": "app-scan"})
            counts[review.status] += 1
    print("Label Studio:", ", ".join(f"{k} {v}" for k, v in sorted(counts.items())) or "nothing to upload")
    if counts["match"]:
        print(f"  {counts['match']} train scans matched the confirmed cards and were accepted automatically.")


# Scans of the other games (by the sidecar's detector model) go to their own raw archives.
OTHER_ARCHIVES = {"vengeance": "app_scans_vengeance", "skyjo": "app_scans_skyjo"}


def game_of(sidecar: Path) -> str:
    """"flip7", "vengeance" or "skyjo" from the sidecar's model_version (no sidecar: Flip 7)."""
    try:
        model = str(json.loads(sidecar.read_text()).get("model_version", "")).lower()
    except (OSError, ValueError):
        return "flip7"
    if "veng" in model:
        return "vengeance"
    if "skyjo" in model:
        return "skyjo"
    return "flip7"


def read_sidecars(images: list[Path]) -> dict[str, dict]:
    out = {}
    for im in images:
        try:
            out[im.stem] = json.loads(im.with_suffix(".json").read_text())
        except (OSError, ValueError):
            pass
    return out


def plan_splits(game: str, images: list[Path]) -> dict[str, splits.Decision]:
    d = splits.plan(game, images, read_sidecars(images))
    print(f"  {game} split: " + (", ".join(f"{k} {v}" for k, v in sorted(Counter(x.split for x in d.values()).items())) or "nothing new"))
    return d


def record_left_out(game: str, decisions: dict[str, splits.Decision]) -> None:
    rows = [(game, s, d.reason) for s, d in sorted(decisions.items()) if d.split == splits.LEFT_OUT]
    if not rows:
        return
    new = not LEFT_OUT.exists()
    with open(LEFT_OUT, "a", newline="") as f:
        w = csv.writer(f)
        if new:
            w.writerow(["game", "stem", "reason"])
        w.writerows(rows)
    for _, s, r in rows:
        print(f"  left out of both splits: {s} ({r})")


def run_check(games: list[str]) -> int:
    cmd = [sys.executable, str(ML / "scripts" / "check_splits.py")]
    for g in games:
        cmd += ["--game", g]
    return subprocess.run(cmd, cwd=ML).returncode


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--from-dir", type=Path, help="folder with scan7_*.jpg/.json instead of pulling via adb")
    ap.add_argument("--no-prelabel", action="store_true", help="only copy + sync, no annotations/hints")
    ap.add_argument("--review-all", action="store_true",
                    help="app confirmations may be wrong: nothing is auto-accepted, every train scan gets the\n                         model boxes + a hint with both card lists")
    args = ap.parse_args()

    RAW.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        src = Path(tmp)
        if args.from_dir:
            src = args.from_dir.expanduser()
        else:
            pull_from_phone(src)
        found = sorted(p for p in src.rglob("scan7_*") if p.suffix.lower() in {".jpg", ".json"})
        # The phone (and an export) keeps the photos and the sidecars in different folders.
        sidecars = {p.stem: p for p in found if p.suffix.lower() == ".json"}
        new_images, other = [], {}
        for p in found:
            game = game_of(sidecars.get(p.stem, p.with_suffix(".json")))
            if game != "flip7":
                # Another game's scan (With a Vengeance / Skyjo): its own raw archive, never the Flip 7 set.
                archive = DATA / OTHER_ARCHIVES[game] / p.stem[6:14]
                if not any((DATA / OTHER_ARCHIVES[game]).rglob(p.name)):
                    archive.mkdir(parents=True, exist_ok=True)
                    shutil.copy2(p, archive / p.name)
                    if p.suffix.lower() == ".jpg":
                        other.setdefault(game, []).append(archive / p.name)
                continue
            target = RAW / p.name
            if target.exists():
                continue
            shutil.copy2(p, target)
            if p.suffix.lower() == ".jpg":
                new_images.append(target)
    for game, ims in sorted(other.items()):
        print(f"{len(ims)} new {game} scans -> data/{OTHER_ARCHIVES[game]}/ (not in the Flip 7 set)")
        record_left_out(game, plan_splits(game, ims))
    print(f"{len(new_images)} new scans ({len(found)} files found)")
    if not new_images:
        return run_check(sorted(other)) if other else 0

    manifest = DATA / "manifest.csv"
    decisions = plan_splits("flip7", new_images)
    record_left_out("flip7", decisions)
    rows, new_train = [], []
    for img in new_images:
        split = decisions[img.stem].split if img.stem in decisions else splits.LEFT_OUT  # already in the dataset: never moved
        if split == splits.LEFT_OUT:
            continue
        rel = f"real_photos/{split}/app_{img.name}"
        dst = DATA / rel
        if dst.exists():
            continue
        shutil.copy2(img, dst)
        rows.append({"path": rel, "source": f"app_scans/{img.name}", "notes": "app scan (Save scans for training)"})
        if split == "train":
            new_train.append(dst)
    with open(manifest, newline="") as f:
        existing = list(csv.DictReader(f))
    with open(manifest, "w", newline="") as f:
        w = csv.DictWriter(f, fieldnames=["path", "source", "notes"])
        w.writeheader()
        w.writerows(sorted(existing + rows, key=lambda r: r["path"]))
    print(f"  train +{len(new_train)}, test +{len(rows) - len(new_train)} (manifest updated)")

    run = lambda *cmd: subprocess.run(cmd, cwd=ML.parent, check=True)
    run("uv", "run", "--project", "ml", "python", "ml/labeling/setup_projects.py")
    if not args.no_prelabel:
        upload_reviews([(DATA / r["path"]) for r in rows], review_all=args.review_all)
    return run_check(["flip7", *sorted(other)])


if __name__ == "__main__":
    sys.exit(main())
