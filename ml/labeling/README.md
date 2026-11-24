# Real photo labeling (Label Studio)

Milestone 3 labels the real photos in `ml/data/real_photos/{train,test}` with boxes for the
23 card classes and exports them as a YOLO dataset.

Install Label Studio (tested with 1.23.2) as an isolated uv tool, not in the ML venv:

```bash
uv tool install --python 3.12 label-studio
```

All Label Studio state (SQLite DB, exports, credentials) is in `ml/labeling/ls_data/`
(gitignored). Label Studio never copies or modifies the photos; it serves them read-only
from `ml/data` (Local Files storage).

## 1. Start

```bash
ml/labeling/start.sh          # http://localhost:8080, Ctrl+C to stop
```

The first start creates an admin user and writes `ml/labeling/ls_data/credentials.txt`
(`LS_EMAIL`, `LS_PASSWORD`, `LS_TOKEN`). Log in with that email and password.
Analytics and the update check are off, and the server listens on 127.0.0.1 only.

## 2. Create projects / sync new photos (in a second terminal)

```bash
uv run --project ml python ml/labeling/setup_projects.py
```

The script is idempotent. It creates **scan7 train** (`real_photos/train`) and **scan7 test**
(`real_photos/test`) with the generated label config, and syncs both folders. Run it again
(or click *Settings > Cloud Storage > Sync Storage* in a project) after adding photos;
new files become new tasks and existing labels stay. The test project is separate on
purpose, because test labels must never end up in training.

`make_config.py` generates the label config from `ml/config/cards.yaml` (the class order is the YOLO id order):

```bash
uv run --project ml python ml/labeling/make_config.py   # then re-run setup_projects.py
```

**Skyjo (Scanjo).** Every script here works on the Skyjo projects when `LS_GAME=skyjo` is set:
**scanjo train** (`skyjo_real/train`) and **scanjo test** (`skyjo_real/test`), labels from
`config/cards_skyjo.yaml` (`label_config_skyjo.xml`), outputs in `out/real_skyjo` and
`out/ai_review_skyjo`. The split is by scene: every photo of one layout is on the same side.

```bash
LS_GAME=skyjo uv run --project ml python ml/labeling/setup_projects.py
LS_GAME=skyjo uv run --project ml python ml/labeling/export_yolo.py   # -> ml/out/real_skyjo
```

## Train or test? (`scripts/splits.py`, limits in `config/splits.yaml`)

Photos of one table must never be in both splits. The same rule holds for Flip 7, With a Vengeance and Skyjo, for app
scans and phone photos: **a whole game night** (same game, same local date, the night ends at 06:00) goes to one split.

- A night that already has images follows them; existing images never move. A new night is drawn from its date
  (about 20 % test), so the import order doesn't matter. Nights are few, so the share can be far from 20 %.
- A night that is already in both splits (old imports): new images go to train unless they could be a twin of a test
  image, then they stay out of both. The same for images without a usable time. They are listed in `data/left_out.csv`.
- `import_app_scans.py` does this for Flip 7 and prints the plan for the other games. For photos and the datasets built
  by hand: `uv run python scripts/splits.py plan --game vengeance <photos>` (read-only).

```bash
cd ml && uv run python scripts/check_splits.py                  # exit 1 on a new possible twin or a file in both splits
uv run python scripts/check_splits.py --write-clean out/eval/clean   # clean test lists: <game>_clean_test.txt
```

Run the check after every import, before building a mix and before an evaluation. Pairs that were looked at are in
`data/known_twins.json` (local; `twin: true` = same layout, `false` = different). Test images with a known twin stay
where they are but are not on the clean lists, which are the reference for comparing models. The check can't see undated
images, rows without labels, or a neighbour's row that is cut off and not labelled.

## 3. Label

Open a project, click *Label All Tasks*. Select a class (click, or hotkey), then drag a box.

| Hotkey | Class | Hotkey | Class |
|---|---|---|---|
| `0`-`9` | `00`-`09` | `a s d f g` | `plus2 plus4 plus6 plus8 plus10` |
| `q` | `10` | `x` | `x2` |
| `i` | `11` | `z` | `freeze` |
| `l` | `12` | `t` | `flip3` |
| `c` | `second_chance` | `n` | `back` |

The rules match the synthetic data:
- Draw **tight, axis-aligned boxes around the visible part** of each card (corners included,
  no table margin). For a rotated card the box encloses the whole rotated card.
- Face-down cards are `back`.
- **Skip cards that are more than ~70% hidden** (no box at all).
- Label every other card in the photo, including partly visible cards of neighbouring rows
  and cards cut off by the image edge (if at least ~30% is visible).
- For a photo without any cards, *Submit* with no boxes. The export includes it as a
  background image only with `--include-unlabeled`.
- Submit with `Ctrl+Enter`. Zoom with the mouse wheel; use the hand (pan) tool to move around.

## 4. Export to YOLO

Label Studio must be running.

```bash
uv run --project ml python ml/labeling/export_yolo.py
```

The script writes `ml/out/real/{train,test}/{images,labels}` and `ml/out/real/dataset.yaml`
(`val`/`test` = the real test set). Class ids come from `cards.yaml`, not from Label Studio's
own YOLO export. It symlinks the images but writes upright copies of photos with an EXIF
rotation tag, so the boxes (which Label Studio stores relative to the upright, EXIF-applied
image) match what Ultralytics loads. It exports only labeled tasks. `--include-unlabeled`
also exports unlabeled photos as empty (background) images, and `--copy` copies instead of
symlinking. Each run rebuilds the output folder.

## 5. Pre-labeling with a model (later)

Once a synthetic-trained model exists, predict on the train photos and upload the boxes as
editable pre-labels:

```bash
uv run --project ml yolo predict model=ml/runs/.../best.pt source=ml/data/real_photos/train \
    save_txt=True save_conf=True project=ml/out/prelabel name=v1
uv run --project ml python ml/labeling/import_predictions.py ml/out/prelabel/v1/labels --model-version v1
```

Then open tasks and correct the boxes instead of drawing them. Add `--replace` to overwrite
predictions of the same model version, `--min-conf 0.25` to drop weak boxes.
Do not pre-label the test project (it would bias the test labels towards the model).

## Files

- `start.sh` starts the server (env, data dir, first-run admin user).
- `make_config.py` writes `label_config.xml`, the labeling UI config, from `cards.yaml` (`LS_GAME=skyjo`: `label_config_skyjo.xml` from `cards_skyjo.yaml`).
- `setup_projects.py` creates the projects and their Local Files storage, then syncs them.
- `export_yolo.py` turns the annotations into a YOLO dataset.
- `import_predictions.py` turns YOLO predictions into Label Studio pre-labels.
- `lsutil.py` has shared REST helpers and paths.
- `ls_data/` holds the runtime state and is gitignored. Delete it to start from scratch.
