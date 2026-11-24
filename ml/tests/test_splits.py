"""Train/test split of real photos (scripts/splits.py, check_splits.py). Invented sidecars only.
Run: cd ml && uv run python -m unittest discover -s tests"""
import itertools
import json
import sys
import tempfile
import unittest
from collections import Counter
from datetime import datetime
from pathlib import Path
from unittest import mock

ML = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ML / "scripts"))
import check_splits as cs  # noqa: E402
import splits as sp  # noqa: E402
from splits import LEFT_OUT, TEST, TRAIN, Shot, assign  # noqa: E402


def sidecar(ts, cards=("07", "08", "12"), **o):
    return {"timestamp": ts, "outcome": {"cards": list(cards), "ignored": [], "excluded": [], **o}, "detections": []}


def scan(ts, cards=("07", "08", "12")):
    stem = "scan7_" + ts[:19].replace("-", "").replace(":", "").replace("T", "_") + "_000"
    sc = sidecar(ts, cards)
    return Shot(stem, sp.shot_time(stem, sc), sp.cards_of_sidecar(sc))


def splits_of(d):
    return {x.split for x in d.values()}


NIGHTS = [f"2027-{m:02d}-{d:02d}" for m in (1, 2, 3) for d in range(1, 29)]
TEST_NIGHT = next(n for n in NIGHTS if sp.new_night_split("flip7", n.replace("-", "")) == TEST)
TRAIN_NIGHT = next(n for n in NIGHTS if sp.new_night_split("flip7", n.replace("-", "")) == TRAIN)


class TimeTest(unittest.TestCase):
    def test_sidecar_offset_and_utc_photo_name(self):
        self.assertEqual(sp.shot_time("x", sidecar("2026-11-22T00:01:45.478+01:00")), datetime(2026, 11, 22, 0, 1, 45, 478000))
        self.assertEqual(sp.shot_time("PXL_20261113_233919739"), datetime(2026, 11, 14, 0, 39, 19))  # winter
        self.assertEqual(sp.shot_time("PXL_20261018_105531543"), datetime(2026, 10, 18, 12, 55, 31))  # summer
        self.assertEqual(sp.shot_time("app_scan7_20261121_223545_676"), datetime(2026, 11, 21, 22, 35, 45))

    def test_missing_or_invalid(self):
        self.assertIsNone(sp.shot_time("single_07_01"))
        self.assertIsNone(sp.shot_time("PXL_20261399_995099000"))
        self.assertEqual(sp.shot_time("scan7_20270101_120000_000", {"timestamp": "rubbish"}), datetime(2027, 1, 1, 12, 0, 0))
        self.assertIsNone(sp.shot_time("nothing", {"timestamp": None, "timestamp_millis": "x"}))

    def test_night_ends_at_six(self):
        self.assertEqual(sp.night(datetime(2027, 1, 2, 1, 0)), "20270101")
        self.assertEqual(sp.night(datetime(2027, 1, 2, 5, 59)), "20270101")
        self.assertEqual(sp.night(datetime(2027, 1, 2, 6, 0)), "20270102")

    def test_cards(self):
        self.assertEqual(sp.cards_of_sidecar(sidecar("x", ["07"], ignored=["back"], excluded=["03"])), Counter(["07", "back", "03"]))
        self.assertEqual(sp.cards_of_sidecar({"outcome": None, "detections": [{"label": "05"}]}), Counter(["05"]))
        self.assertIsNone(sp.cards_of_sidecar({"outcome": None, "detections": []}))


class AssignTest(unittest.TestCase):
    def test_rescans_stay_together(self):
        new = [scan(f"{TEST_NIGHT}T20:00:{s:02d}+01:00") for s in (1, 9, 40)]
        self.assertEqual(splits_of(assign("flip7", new, {})), {TEST})

    def test_two_players_in_one_round_stay_together(self):
        new = [scan(f"{TRAIN_NIGHT}T20:00:00+01:00", ["01", "02"]), scan(f"{TRAIN_NIGHT}T20:00:20+01:00", ["11", "12", "freeze"])]
        self.assertEqual(splits_of(assign("flip7", new, {})), {TRAIN})

    def test_two_games_one_evening_are_one_night_each(self):
        new = [scan(f"{TEST_NIGHT}T18:00:00+01:00"), scan(f"{TEST_NIGHT}T23:30:00+01:00", ["00"]), scan(f"{TEST_NIGHT}T18:00:05+01:00", ["05"])]
        self.assertEqual(len(splits_of(assign("flip7", new, {}))), 1)
        # another game's night is decided on its own
        self.assertEqual({sp.new_night_split(g, "20270105") for g in ("flip7", "vengeance", "skyjo")} - {TRAIN, TEST}, set())

    def test_after_midnight_belongs_to_the_evening(self):
        new = [scan(f"{TEST_NIGHT}T23:59:00+01:00"), scan("2027-" + TEST_NIGHT[5:8] + f"{int(TEST_NIGHT[8:]) + 1:02d}T01:00:00+01:00", ["00", "01"])]
        self.assertEqual(len({sp.night(n.when) for n in new}), 1)
        self.assertEqual(splits_of(assign("flip7", new, {})), {TEST})

    def test_photo_and_scan_of_the_same_table(self):
        a = scan("2027-01-05T21:00:00+01:00", ["07", "08", "12"])
        photo = Shot("PXL_20270105_200030000", sp.shot_time("PXL_20270105_200030000"), None)  # cards unknown
        self.assertTrue(sp.possible_twins(a, photo))
        self.assertEqual(sp.night(a.when), sp.night(photo.when))
        for order in ([a, photo], [photo, a]):
            self.assertEqual(len(splits_of(assign("flip7", order, {}))), 1)

    def test_follows_the_existing_split(self):
        old = scan(f"{TRAIN_NIGHT}T20:00:00+01:00")
        for existing in (TRAIN, TEST):
            new = scan(f"{TRAIN_NIGHT}T22:45:00+01:00", ["00", "01", "02"])
            d = assign("flip7", [new], {existing: [old]})
            self.assertEqual(d[new.stem].split, existing)
            self.assertNotIn(old.stem, d)  # existing images are never assigned again

    def test_mixed_night(self):
        ex = {TRAIN: [scan("2027-01-05T18:00:00+01:00", ["00"])], TEST: [scan("2027-01-05T20:00:00+01:00", ["07", "08", "12"])]}
        twin = scan("2027-01-05T20:01:30+01:00", ["07", "08", "12"])
        other = scan("2027-01-05T20:01:40+01:00", ["01", "02", "flip3"])
        unknown = Shot("PXL_20270105_190100000", sp.shot_time("PXL_20270105_190100000"), None)
        late = scan("2027-01-05T22:30:00+01:00", ["07", "08", "12"])
        d = assign("flip7", [twin, other, unknown, late], ex)
        self.assertEqual(d[twin.stem].split, LEFT_OUT)
        self.assertEqual(d[unknown.stem].split, LEFT_OUT)  # unknown cards next to a test image
        self.assertEqual(d[other.stem].split, TRAIN)
        self.assertEqual(d[late.stem].split, TRAIN)

    def test_twin_across_the_six_o_clock_border(self):
        ex = {TEST: [scan("2027-01-05T05:59:00+01:00")], TRAIN: [scan("2027-01-05T10:00:00+01:00", ["00"])]}
        new = scan("2027-01-05T06:00:30+01:00")
        self.assertEqual(assign("flip7", [new], ex)[new.stem].split, LEFT_OUT)

    def test_missing_or_invalid_timestamp_is_left_out(self):
        for s in (Shot("single_07_01", None, Counter(["07"])), Shot("PXL_20261399_995099000", sp.shot_time("PXL_20261399_995099000"), None)):
            self.assertEqual(assign("flip7", [s], {})[s.stem].split, LEFT_OUT)

    def test_deterministic_and_order_independent(self):
        new = [scan(f"2027-02-{d:02d}T2{h}:0{m}:00+01:00", [c]) for d in range(1, 8) for h, m, c in ((0, 1, "01"), (1, 5, "02"))]
        ref = assign("flip7", new, {})
        self.assertEqual(ref, assign("flip7", list(reversed(new)), {}))
        # one by one, in several orders: each import sees the earlier ones as existing images
        for order in itertools.islice(itertools.permutations(new[:6]), 0, 720, 97):
            ex, got = {TRAIN: [], TEST: []}, {}
            for n in order:
                d = assign("flip7", [n], ex)[n.stem]
                got[n.stem] = d.split
                ex[d.split].append(n)
            self.assertEqual(got, {n.stem: ref[n.stem].split for n in order})

    def test_share_of_test_nights(self):
        nights = [sp.new_night_split("flip7", f"2030{m:02d}{d:02d}") for m in range(1, 13) for d in range(1, 29)]
        self.assertAlmostEqual(nights.count(TEST) / len(nights), sp.CONFIG["test_percent"] / 100, delta=0.07)


class CheckTest(unittest.TestCase):
    def setUp(self):
        self.ex = {TRAIN: [scan("2027-01-05T20:00:00+01:00"), scan("2027-01-05T21:00:00+01:00", ["00", "01"])],
                   TEST: [scan("2027-01-05T20:01:00+01:00"), scan("2027-01-05T23:00:00+01:00", ["05"])]}
        self.pair = (self.ex[TEST][0].stem, self.ex[TRAIN][0].stem)

    def test_new_twin_known_twin_and_judged_pair(self):
        self.assertEqual(cs.check(self.ex, {})[0], [self.pair])
        new, confirmed, _ = cs.check(self.ex, {self.pair: True})
        self.assertEqual((new, confirmed), ([], [self.pair]))
        self.assertEqual(cs.clean_list(self.ex, confirmed), [self.ex[TEST][1].stem])
        new, confirmed, _ = cs.check(self.ex, {self.pair: False})
        self.assertEqual((new, confirmed, len(cs.clean_list(self.ex, confirmed))), ([], [], 2))

    def test_same_file_in_both(self):
        self.assertEqual(cs.check({TRAIN: self.ex[TRAIN], TEST: [self.ex[TRAIN][0]]}, {self.pair: True})[2], [self.ex[TRAIN][0].stem])

    def test_known_list_and_exit_code(self):
        with tempfile.TemporaryDirectory() as tmp:
            f = Path(tmp) / "known.json"
            f.write_text(json.dumps({"flip7": [{"test": "a", "train": "b", "twin": True}]}))
            self.assertEqual(cs.load_known(f)["flip7"], {("a", "b"): True})
            self.assertEqual(cs.load_known(Path(tmp) / "none.json")["skyjo"], {})
            for known, code in (({}, 1), ({"flip7": {self.pair: True}}, 0)):
                with mock.patch.object(cs, "load_known", return_value={g: known.get(g, {}) for g in sp.GAMES}), \
                        mock.patch.object(sp, "load_existing", return_value=self.ex), mock.patch("builtins.print"), \
                        mock.patch.object(sys, "argv", ["check_splits.py", "--game", "flip7"]):
                    self.assertEqual(cs.main(), code)


class LoadTest(unittest.TestCase):
    def test_labels_win_over_the_sidecar(self):
        with tempfile.TemporaryDirectory() as tmp:
            lab = Path(tmp) / "l.txt"
            lab.write_text("1 .5 .5 .1 .1\n1 .2 .2 .1 .1\n")
            s = sp.load_shot("flip7", Path(tmp) / "scan7_20270105_200000_000.jpg", sidecar("2027-01-05T20:00:00+01:00", ["12"]), lab, ["00", "01"])
            self.assertEqual(s.cards, Counter({"01": 2}))
            s = sp.load_shot("flip7", Path(tmp) / "scan7_20270105_200000_000.jpg", sidecar("2027-01-05T20:00:00+01:00", ["12"]))
            self.assertEqual(s.cards, Counter(["12"]))


if __name__ == "__main__":
    unittest.main()
