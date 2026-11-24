# Development

This page covers setup, the data layout and the ML stages. The plan is in [BRIEF.md](BRIEF.md). Coding agents read [AGENTS.md](../../AGENTS.md) first; it has the commands, hard rules, decisions and conventions.

## Branding
The app is called **Scan7** and uses a dark "Deep Cyan" theme with the Unbounded and DM Mono fonts. The brand kit and its rules are in [brand/BRAND.md](../../brand/BRAND.md); in the app, see `ui/theme/` (`Scan7Theme`, `Scan7Theme.colors`, `Scan7Wordmark`). The font licenses are in [docs/third_party/](../third_party/).

## Layout
- `ml/` has the Python code for card cutouts, synthetic data, training and export.
- `app/` has the Android app (Kotlin and Jetpack Compose).
- `docs/` has the privacy policy, store listing and licences; `docs/dev/` has the plan, specs and release checklist.

## Setup

### ML environment
Requires [uv](https://docs.astral.sh/uv/). It fetches Python 3.12 automatically.

```sh
cd ml
uv sync                 # creates ml/.venv with Python 3.12 and installs deps
uv run python --version # prints Python 3.12.x
```

Run any script with `uv run python scripts/<name>.py` from `ml/`.

### Android
- The Android SDK is in `~/Library/Android/sdk`. Add `platform-tools` to PATH for `adb`:
  ```sh
  export PATH="$HOME/Library/Android/sdk/platform-tools:$PATH"
  ```
- Test on a real phone over USB (enable USB debugging, then `adb devices`).
- The detector model isn't in git: after cloning run `cd app && ./gradlew downloadModel` (or export your own, stage 5).
- The default build is the Play build with multiplayer (beta, Google Play services Nearby, *Share this game* / *Join a game*; spec in [docs/dev/MULTI_DEVICE.md](MULTI_DEVICE.md)). `./gradlew -Pscan7.foss=true …` builds without Play services and without multiplayer (F-Droid).
- Releases (signing, versioning, Play / GitHub / F-Droid) are described in [docs/dev/RELEASE.md](RELEASE.md).

### Tests
- **Quick checks** (every change): `./gradlew testDebugUnitTest` (JVM) and `ANDROID_SERIAL=<serial> ./gradlew -Pscan7.idSuffix=.uitest connectedDebugAndroidTest` (DB / migrations / Compose flow tests). The connected run skips the release suite.
- **Release suite** (before a release, ~170 scenarios, ~13 min on the managed device, ~45 min on a mini emulator): game-rule scenarios that drive the UI like a browser test, in `app/app/src/androidTest/java/net/moesli/scan7/ui/e2e` (README there: DSL, `@ReleaseTest`, `@KnownBug`). Run it with `scripts/release-tests.sh`, which uses the Gradle Managed Device `pixel6Api34Atd` (headless ATD emulator, Google APIs, API 34; first run downloads the image; one device at a time on the 16 GB Mac). It is the same as `cd app && ./gradlew -Pscan7.releaseTests=true pixel6Api34AtdDebugAndroidTest`. On a mini emulator, use `scripts/release-tests.sh --device localhost:5565 [Class …]`, which runs class by class with `am instrument` (the 2 GB emulators can OOM-kill a single long run). Open bugs and spec questions found by the suite are in [TEST_FINDINGS.md](TEST_FINDINGS.md).

## Input data
Photos are **not in git** because they are large and some are private. A local `ml/data/manifest.csv` (not in git) lists every file with its original camera filename. Back up `ml/data/` separately.

The folders are listed below. File names matter in `cards_flat/`.

| Folder | Content |
|---|---|
| `ml/data/cards_flat/` | One straight-on photo per card on a dark background, named by class: `00.jpg` … `12.jpg`, `plus2.jpg`, `plus4.jpg`, `plus6.jpg`, `plus8.jpg`, `plus10.jpg`, `x2.jpg`, `freeze.jpg`, `flip3.jpg`, `second_chance.jpg`, `back.jpg`. Extra photos of the same class: `07_2.jpg`, `07_3.jpg`, … |
| `ml/data/cards_flat_vengeance/` | Same for Flip 7: With a Vengeance (German "Voll fies!"), classes from `ml/config/cards_vengeance.yaml`: `01` … `13`, `lucky13`, `unlucky7`, `zero`, `div2`, `minus2` … `minus10`, `just_one_more`, `swap`, `steal`, `discard`, `flip4` (+ `flip4_2`), `back` (all 28 classes). Raw shots (incl. table scenes) in `ml/data/vengeance_raw/`, `vengeance_raw2/` |
| `ml/data/backgrounds/` | 30–50 photos of tables, floors, fabrics, desk mats, with no cards |
| `ml/data/real_photos/train/` | Real game photos for fine-tuning (to be labeled) |
| `ml/data/real_photos/test/` | Real game photos for evaluation only. **Never train on these.** |
| `ml/data/app_scans/` | Raw frames saved by the app ("Save scans for training"), pulled with `scripts/import_app_scans.py`, which copies them into `real_photos/train|test` |
| `ml/data/unused/` | Kept for reference, not used (Flip 7 box shots, 12 on light background) |

## Stages
| # | Stage | Command | Status |
|---|---|---|---|
| 1 | Card cutouts | `uv run python scripts/make_cutouts.py` | done |
| 2 | Synthetic data | `cd ml && uv run python scripts/gen_synth.py --count 5000` (preview: `scripts/preview_synth.py`) | done |
| 3 | Real photo labeling | `ml/labeling/start.sh`, see [ml/labeling/README.md](../../ml/labeling/README.md) | done |
| 4 | Training & evaluation | `uv run python scripts/train.py …` (see AGENTS.md; run `scripts/check_splits.py` first: train/test split by whole game night, [ml/labeling/README.md](../../ml/labeling/README.md)) | done (shipped: ft_v5 @ 800 px) |
| 5 | Export to LiteRT | `cd ml && uv run scripts/export.py <checkpoint>` (own env, not `uv run python`; installs into app assets, model not in git) | done (app ships fp32; int8 kept for CPU-only devices) |
| 6 | Android app | `cd app && ./gradlew installDebug` | debug screens + live detector on GPU; game flow pending (APP_FLOW.md) |
| 7 | Scoring logic | `cd app && ./gradlew testDebugUnitTest` | done |

## Stage 1: card cutouts
```sh
cd ml
uv run python scripts/make_cutouts.py            # add --measure to re-measure aspect / corner radius, --debug for detection overlays
uv run python scripts/make_cutouts.py --config config/cards_vengeance.yaml   # With a Vengeance -> out/cutouts_vengeance
uv run python scripts/gen_synth.py --config config/synth_vengeance.yaml --count 5000 --seed 1 --workers 6   # its synth data (base: synth.yaml) -> out/synth_vengeance
```
- With a Vengeance has its own cards config (`paths:` = src / extra / out dirs; `cutouts.chroma` for the navy back, whose edge is as dark as the mat) and synth config (`cards_config`, `cutouts:` dir list with per-dir class filter + banner word area, `out`). It uses Vengeance cutouts only (a separate model; the Flip 7 model stays as it is).
- **Vengeance model** (separate, 28 classes, ids from `config/cards_vengeance.yaml`): stage 1 synth training on mini, initialised from Flip 7 `ft_v5` (head re-initialised for 28 classes), same settings as the Flip 7 synth stage but at 800 px:
  ```sh
  rsync -a --exclude '*.cache' ml/out/synth_vengeance/ pmo@mini:scan7-ml/out/synth_vengeance/   # then path: /home/pmo/scan7-ml/out/synth_vengeance in its dataset.yaml
  ssh pmo@mini 'cd ~/scan7-ml && . ./env-mini.sh && nohup nice -n 10 python scripts/train.py --model runs/ft_v5/weights/best.pt --data /home/pmo/scan7-ml/out/synth_vengeance/dataset.yaml --imgsz 800 --epochs 60 --patience 15 --batch 16 --device cpu --name veng_synth_v1 > train_veng_synth_v1.log 2>&1 &'
  ```
  Result (2026-10-21): best mAP50-95 0.941 (synth val, epoch 50). Then `ft_veng4`, a 12-epoch fine-tune for the 4 (pale mint, misread as 1 / 7 / Unlucky 7 under warm light): `config/synth_vengeance_4.yaml` (base synth_vengeance.yaml: the 4 drawn 4x, warmer `temperature`, more occluders and upside-down cards; 2400 images) + 1500 synth_vengeance + the 29 train scans of `ml/data/app_scans_vengeance/` x6 (split as in import_app_scans.py, 20 % test in `out/real_vengeance/test`), mix in `out/mix_veng4`. It is the app's Vengeance model:
  ```sh
  uv run scripts/export.py runs/ft_veng4/weights/best.pt --imgsz 800 --cards config/cards_vengeance.yaml --asset-dir vengeance --verify-dir data/vengeance_raw   # -> app assets/vengeance/
  ```
  Next: Label Studio sets for the Vengeance photos and scans (real train/test), and fresh scans of the 4 in warm light as a fair test.
- **Skyjo model** (Scanjo; separate, 16 classes `-2` … `12` + `back`, ids from `config/cards_skyjo.yaml` = the app's `SkyjoCard` labels): photos 2026-10-23 in `ml/data/skyjo_photos/` (86: 47 from a zip, 39 `*_album.jpg` from a shared album; two flat sets of −2…12 on the black mat and on wood plus the back on black, copied as `data/cards_flat_skyjo/<label>.jpg` / `<label>_2.jpg` / `back.jpg`; a third flat set and a back on a white sheet, which can't be cut out reliably, and 40 layouts are for the real set). The wood photos are found by the card's white edge (`cutouts.white_edge`, brightness alone takes the light wood too). Synth: `grid` layout (3 × 4, columns cleared, single cards missing / face down, a neighbour's grid beside it, deck + discard pile):
  ```sh
  uv run python scripts/make_cutouts.py --config config/cards_skyjo.yaml     # -> out/cutouts_skyjo
  uv run python scripts/gen_synth.py --config config/synth_skyjo.yaml --workers 8   # 6000 images -> out/synth_skyjo
  ssh pmo@mini 'cd ~/scan7-ml && . ./env-mini.sh && nohup nice -n 10 python scripts/train.py --model runs/ft_v5/weights/best.pt --data /home/pmo/scan7-ml/out/synth_skyjo/dataset.yaml --imgsz 800 --epochs 40 --patience 10 --batch 16 --device cpu --name skyjo_synth_v1 > train_skyjo_synth_v1.log 2>&1 &'
  ```
  Started 2026-10-23 (~25 min per epoch; its synth data still had a back cut out of a layout photo). Then `skyjo_ft2`, a 15-epoch fine-tune from its best.pt on `config/synth_skyjo_2.yaml` (base synth_skyjo.yaml: the real back, 18 % close-ups of one or two cards up to 1.15 × the short side; 4000 images), started on mini by `~/scan7-ml/next_skyjo_ft2.sh` when skyjo_synth_v1 ends. Results (2026-10-24): skyjo_synth_v1 ran all 40 epochs (synth val mAP50-95 0.988); skyjo_ft2 stopped early after 6 (best epoch 1, 0.987). On the photos ft2 reads grids better (fewer misread 11/12) but still misses or misreads some sideways close-ups; it is the app's test model for now. Real set: `ml/data/skyjo_real/{train,test}` (70 / 16 photos, split by scene; the 30 flat cut-out sources are train only) in the Label Studio projects **scanjo train** / **scanjo test** (`LS_GAME=skyjo`, ml/labeling/README.md), labeled with `ai_review.py --imgsz 800 --weights runs/skyjo_ft2/weights/best.pt`. Next: fine-tune on the real train photos plus synth, evaluate on scanjo test, export with `--cards config/cards_skyjo.yaml --asset-dir skyjo`.
- The input is `ml/data/cards_flat/*.jpg`, one photo per card on the dark mat. The file stem is the class (`<class>_<n>.jpg` is an extra photo of the same class).
- The script writes upright, perspective-corrected RGBA cutouts (600×832 px) with an anti-aliased rounded-corner alpha to `ml/out/cutouts/<stem>.png`. It trims a few px off each edge so no mat remains and leaves the colors as photographed. `ml/out/cutouts/contact_sheet.jpg` shows all cutouts on a checkerboard with the banner box outlined in magenta on number cards.
- To find a card, the script thresholds the HSV brightness (Otsu), takes the convex hull of the largest blob, fits a line to the straight middle part of each edge, intersects these lines for the 4 sharp corners and computes the homography.
- `ml/config/cards.yaml` holds the fixed class list (ids 0–22 = YOLO class order), measured card geometry (aspect w/h 0.721, corner radius 0.042 × width), the word-banner box on number cards (`[x0, y0, x1, y1]` as fractions of card size), and per-photo rotation overrides for photos where the card isn't upright (`flip3: 90`, `plus8: 180`, `second_chance: 180`). Add an entry there when a new photo comes out rotated.
