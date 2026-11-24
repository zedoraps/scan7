"""Read-only check: no photo of a table may be in both train and test.

    uv run python scripts/check_splits.py                       # all games; exit code 1 on a new possible twin
    uv run python scripts/check_splits.py --game flip7 --seconds 600
    uv run python scripts/check_splits.py --write-clean out/eval/clean   # clean test lists (test images without a confirmed twin)

Run it after every import, before building a mix and before an evaluation. Possible twins: scripts/splits.py.
Pairs already judged by eye are in data/known_twins.json (local, like manifest.csv):
  {"<game>": [{"test": stem, "train": stem, "twin": true|false}, ...]}    twin=false: looked at, different layout.
A test image with a confirmed twin is not "clean": evaluations compare models on the clean list, because models that
trained on the twin have an advantage there. Confirmed pairs only show up as a count; the images stay where they are.
"""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import splits  # noqa: E402

KNOWN = splits.ML / "data" / "known_twins.json"


def load_known(path: Path = KNOWN) -> dict[str, dict[tuple[str, str], bool]]:
    raw = json.loads(path.read_text()) if path.exists() else {}
    return {g: {(p["test"], p["train"]): bool(p["twin"]) for p in raw.get(g, [])} for g in splits.GAMES}


def check(existing: dict, known: dict[tuple[str, str], bool], seconds: float | None = None):
    """(new possible twins, confirmed pairs still in both splits, same stem in both splits)"""
    pairs = splits.cross_twins(existing, seconds)
    same = sorted({s.stem for s in existing["train"]} & {s.stem for s in existing["test"]})
    stems = {"train": {s.stem for s in existing["train"]}, "test": {s.stem for s in existing["test"]}}
    confirmed = sorted(p for p, twin in known.items() if twin and p[0] in stems["test"] and p[1] in stems["train"])
    return [p for p in pairs if p not in known], confirmed, same


def clean_list(existing: dict, confirmed: list[tuple[str, str]]) -> list[str]:
    bad = {t for t, _ in confirmed}
    return sorted(s.stem for s in existing["test"] if s.stem not in bad)


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--game", choices=list(splits.GAMES), action="append", help="default: all")
    ap.add_argument("--seconds", type=float, help="time window (default: config/splits.yaml twin_seconds)")
    ap.add_argument("--write-clean", type=Path, metavar="DIR", help="write <game>_clean_test.txt (stems)")
    a = ap.parse_args()
    known, bad = load_known(), 0
    for game in a.game or splits.GAMES:
        ex = splits.load_existing(game)
        n = {s: len(v) for s, v in ex.items()}
        if not n["train"] and not n["test"]:
            print(f"{game}: no photos here, skipped")
            continue
        new, confirmed, same = check(ex, known[game], a.seconds)
        undated = sum(s.when is None for v in ex.values() for s in v)
        print(f"{game}: train {n['train']} test {n['test']}; known twins {len(confirmed)} pairs / {len({t for t, _ in confirmed})} test images; "
              f"NEW possible twins {len(new)}; same file in both {len(same)}; {undated} undated images can't be checked")
        for t, r in new:
            print(f"  NEW  test {t}  ~  train {r}")
        for s in same:
            print(f"  BOTH {s}")
        bad += len(new) + len(same)
        if a.write_clean:
            a.write_clean.mkdir(parents=True, exist_ok=True)
            (a.write_clean / f"{game}_clean_test.txt").write_text("\n".join(clean_list(ex, confirmed)) + "\n")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
