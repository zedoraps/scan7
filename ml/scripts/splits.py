"""Train/test split of the real photos, shared by every import (Flip 7, With a Vengeance, Skyjo).

    uv run python scripts/splits.py plan --game vengeance data/vengeance_photos/20261113/*.jpg   # what would go where (read-only)

Photos of one table must never be in both train and test. The sidecars carry no player / round / game id,
so the group is the whole **game night**: same game, same local date (the night ends at 06:00). That holds every
rescan, every player and every round of a table together, and an app scan with a phone photo of the same table.

assign() gives each new image a split:
  - its night already has images: follow them (all test -> test, all train -> train; existing images never move)
  - its night is already in both (old imports): train only if it has no possible twin in test, else left out
  - a new night: sha1(game + date) decides for the whole night, so it doesn't depend on file names or import order
  - no usable time: left out (its table can't be told), as is anything that could be a twin of the other split
Possible twin: same game, close in time, and similar cards. Unknown cards (a new phone photo without labels) count as similar.
Limits: config/splits.yaml.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
from collections import Counter
from dataclasses import dataclass, field
from datetime import datetime, timedelta
from pathlib import Path
from zoneinfo import ZoneInfo

import yaml

ML = Path(__file__).resolve().parent.parent
CONFIG = yaml.safe_load((ML / "config" / "splits.yaml").read_text())
# game -> photo folders (train/, test/), label folders (YOLO txt), raw archive folder of the app scans' sidecars, class list
GAMES = {
    "flip7": {"images": "data/real_photos/{}", "labels": "out/real/{}/labels", "sidecars": "data/app_scans", "cards": "config/cards.yaml"},
    "vengeance": {"images": "out/real_vengeance/{}/images", "labels": "out/real_vengeance/{}/labels",
                  "sidecars": "data/app_scans_vengeance", "cards": "config/cards_vengeance.yaml"},
    "skyjo": {"images": "data/skyjo_real/{}", "labels": "out/real_skyjo/{}/labels", "sidecars": "data/app_scans_skyjo", "cards": "config/cards_skyjo.yaml"},
}
IMAGE_SUFFIXES = {".jpg", ".jpeg", ".png"}
TRAIN, TEST, LEFT_OUT = "train", "test", "left out"


@dataclass(frozen=True)
class Shot:
    """One photo: file stem, local time of the shot (None = unknown), the cards on it (None = unknown)."""
    stem: str
    when: datetime | None
    cards: Counter | None = field(default=None, compare=False, hash=False)


@dataclass(frozen=True)
class Decision:
    split: str
    reason: str


def shot_time(stem: str, sidecar: dict | None = None) -> datetime | None:
    """Local wall-clock time (naive): sidecar, else the time in the file name (PXL_ = UTC), else None."""
    if sidecar:
        try:
            return datetime.fromisoformat(sidecar["timestamp"]).astimezone(ZoneInfo(CONFIG["timezone"])).replace(tzinfo=None)
        except (KeyError, TypeError, ValueError):
            pass
        try:
            return datetime.fromtimestamp(sidecar["timestamp_millis"] / 1000, ZoneInfo(CONFIG["timezone"])).replace(tzinfo=None)
        except (KeyError, TypeError, ValueError, OverflowError, OSError):
            pass
    m = re.search(r"(PXL_|scan7_)(\d{8})_(\d{6})", stem)
    if not m:
        return None
    try:
        t = datetime.strptime(m[2] + m[3], "%Y%m%d%H%M%S")
    except ValueError:
        return None
    if m[1] == "PXL_":
        t = t.replace(tzinfo=ZoneInfo("UTC")).astimezone(ZoneInfo(CONFIG["timezone"])).replace(tzinfo=None)
    return t


def night(when: datetime) -> str:
    return (when - timedelta(hours=CONFIG["night_starts_at"])).strftime("%Y%m%d")


def cards_of_sidecar(sidecar: dict | None) -> Counter | None:
    """The cards the user confirmed (cards + ignored + excluded), else what the detector saw; None if neither."""
    if not sidecar:
        return None
    o = sidecar.get("outcome")
    if o:
        return Counter(list(o.get("cards") or []) + list(o.get("ignored") or []) + list(o.get("excluded") or []))
    d = [x["label"] for x in sidecar.get("detections") or [] if x.get("label")]
    return Counter(d) if d else None


def possible_twins(a: Shot, b: Shot, seconds: float | None = None) -> bool:
    """Could both show the same cards on the same table? Unknown time or cards: yes (when the known part doesn't rule it out)."""
    seconds = CONFIG["twin_seconds"] if seconds is None else seconds
    if a.when is None or b.when is None:
        return False  # undated images are handled by assign() (never placed) and can't be checked
    if abs((a.when - b.when).total_seconds()) > seconds:
        return False
    if a.cards is None or b.cards is None:
        return True
    shared, union = sum((a.cards & b.cards).values()), sum((a.cards | b.cards).values())
    if not shared:
        return False
    smaller = min(sum(a.cards.values()), sum(b.cards.values()))
    return shared / union >= CONFIG["twin_jaccard"] or (
        shared >= CONFIG["twin_min_shared"] and shared / smaller >= CONFIG["twin_share"])


def new_night_split(game: str, night_key: str) -> str:
    h = int(hashlib.sha1(f"split-v2|{game}|{night_key}".encode()).hexdigest(), 16) % 100
    return TEST if h < CONFIG["test_percent"] else TRAIN


def assign(game: str, new: list[Shot], existing: dict[str, list[Shot]]) -> dict[str, Decision]:
    """Split for every new shot. `existing` = {"train": [...], "test": [...]}; those never move."""
    ex = {s: list(existing.get(s, [])) for s in (TRAIN, TEST)}
    nights = {s: {night(x.when) for x in ex[s] if x.when} for s in (TRAIN, TEST)}
    out: dict[str, Decision] = {}
    by_night: dict[str, list[Shot]] = {}
    for n in sorted(new, key=lambda s: s.stem):
        if n.when is None:
            out[n.stem] = Decision(LEFT_OUT, "no usable time")
        else:
            by_night.setdefault(night(n.when), []).append(n)
    for key, shots in sorted(by_night.items()):
        in_train, in_test = key in nights[TRAIN], key in nights[TEST]
        if in_train and in_test:
            for n in shots:
                twin = any(possible_twins(n, x) for x in ex[TEST])
                out[n.stem] = Decision(LEFT_OUT, "night already in both splits, possible test twin") if twin else Decision(
                    TRAIN, "night already in both splits, no test twin")
            continue
        if in_train or in_test:
            split, why = (TRAIN, "night already in train") if in_train else (TEST, "night already in test")
        else:
            split, why = new_night_split(game, key), "new night"
        other = TEST if split == TRAIN else TRAIN
        for n in shots:  # a twin across the 06:00 border
            clash = any(possible_twins(n, x) for x in ex[other])
            out[n.stem] = Decision(LEFT_OUT, f"possible twin in {other}") if clash else Decision(split, why)
    return out


def cross_twins(existing: dict[str, list[Shot]], seconds: float | None = None) -> list[tuple[str, str]]:
    """(test stem, train stem) of every possible twin across the splits; undated images can't be checked."""
    return sorted((t.stem, r.stem) for t in existing.get(TEST, []) for r in existing.get(TRAIN, [])
                  if t.cards is not None and r.cards is not None and possible_twins(t, r, seconds))


# ---------------------------------------------------------------- reading the datasets

def _sidecar(folder: Path, stem: str) -> dict | None:
    name = stem.removeprefix("app_") + ".json"
    for p in [folder / name, *folder.glob(f"*/{name}")]:
        if p.exists():
            try:
                return json.loads(p.read_text())
            except ValueError:
                return None
    return None


def load_shot(game: str, image: Path, sidecar: dict | None = None, labels: Path | None = None, classes: list[str] | None = None) -> Shot:
    stem = image.stem
    sidecar = sidecar if sidecar is not None else _sidecar(ML / GAMES[game]["sidecars"], stem)
    cards = None
    if labels is not None and classes is not None and labels.exists():
        cards = Counter(classes[int(line.split()[0])] for line in labels.read_text().splitlines() if line.strip())
    if cards is None:
        cards = cards_of_sidecar(sidecar)
    return Shot(stem, shot_time(stem, sidecar), cards)


def load_existing(game: str, ml: Path = ML) -> dict[str, list[Shot]]:
    cfg = GAMES[game]
    path = ml / cfg["cards"]
    classes = [str(c) for c in yaml.safe_load(path.read_text())["classes"]] if path.exists() else None
    out = {}
    for split in (TRAIN, TEST):
        folder, lab = ml / cfg["images"].format(split), ml / cfg["labels"].format(split)
        files = sorted(p for p in folder.iterdir() if p.suffix.lower() in IMAGE_SUFFIXES) if folder.is_dir() else []
        out[split] = [load_shot(game, p, None, lab / f"{p.stem}.txt", classes) for p in files]
    return out


def plan(game: str, images: list[Path], sidecars: dict[str, dict] | None = None) -> dict[str, Decision]:
    existing = load_existing(game)
    known = {s.stem for split in existing.values() for s in split}
    known |= {s.removeprefix("app_") for s in known}
    shots = [load_shot(game, p, (sidecars or {}).get(p.stem)) for p in images if p.stem.removeprefix("app_") not in known]
    return assign(game, shots, existing)


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    p = sub.add_parser("plan", help="show the split of new images without copying anything")
    p.add_argument("--game", choices=list(GAMES), required=True)
    p.add_argument("--json", type=Path, help="also write {stem: {split, reason}} here")
    p.add_argument("images", type=Path, nargs="+")
    a = ap.parse_args()
    sidecars = {}
    for im in a.images:
        sc = im.with_suffix(".json")
        if sc.exists():
            try:
                sidecars[im.stem] = json.loads(sc.read_text())
            except ValueError:
                pass
    d = plan(a.game, a.images, sidecars)
    for stem, x in sorted(d.items()):
        print(f"{x.split:9s} {stem}  ({x.reason})")
    print(dict(Counter(x.split for x in d.values())), f"of {len(a.images)} images ({len(a.images) - len(d)} already in the dataset)")
    if a.json:
        a.json.write_text(json.dumps({s: {"split": x.split, "reason": x.reason} for s, x in sorted(d.items())}, indent=1) + "\n")


if __name__ == "__main__":
    sys.exit(main())
