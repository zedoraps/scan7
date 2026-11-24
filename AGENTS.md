# AGENTS.md

Read this first. It applies to every coding agent working in this repo, whatever the tool.
Keep it short, factual and current: when a command, rule or decision changes, update it here.

## What Scan7 is
An Android app that scans one player's row of Flip 7 cards with the phone camera, detects each
card on-device (YOLO → LiteRT), and computes the score. Players can correct cards before the
score is saved. It is a personal, open-source project.

- Plan and milestones: [docs/dev/BRIEF.md](docs/dev/BRIEF.md) (living document)
- **Design (look, layout, tokens, components): [design/DESIGN_HANDOFF.md](design/DESIGN_HANDOFF.md)** and the prototype `design/reference/RoundScreen.dc.html` (px in the handoff are dp in Compose).
- App flow / game screens spec: [docs/dev/APP_FLOW.md](docs/dev/APP_FLOW.md); screen inventory for design: [docs/dev/SCREENS.md](docs/dev/SCREENS.md); stats + Rewind: [docs/dev/STATS.md](docs/dev/STATS.md)
- Setup, data layout and stage status: [docs/dev/DEVELOPMENT.md](docs/dev/DEVELOPMENT.md)
- Brand kit: [brand/BRAND.md](brand/BRAND.md)
- Labeling workflow: [ml/labeling/README.md](ml/labeling/README.md)
- Release (Play / GitHub / F-Droid, signing, versioning, model download, store listing): [docs/dev/RELEASE.md](docs/dev/RELEASE.md), [docs/store/](docs/store/), privacy policy [docs/privacy.md](docs/privacy.md)

## Repo layout
```
AGENTS.md              agent instructions for every tool (tool-specific files such as .claude/CLAUDE.md only point here)
.agents/skills/        third-party agent skills, managed with `npx skills` (skills-lock.json; .claude/skills links here). Overrides: see Code conventions
README.md              public project page (screenshots, download, license)
changelog/             tenzir-ship changelog: unreleased/ entries, releases/vX.Y.Z/ (notes.md); docs/dev/RELEASE.md
docs/                  privacy.md (Pages), store/ (Play listing), third_party/ (licence texts), readme/ (README images)
docs/dev/              DEVELOPMENT.md (setup, stages), BRIEF.md (plan), APP_FLOW.md, SCREENS.md, STATS.md, MULTI_DEVICE.md, RELEASE.md, UPGRADE.md (updating installed apps: guarantees, tests), PLATFORM_AUDIT.md
brand/                 logo SVG/PNG, colors.xml, BRAND.md (Scan7); scanjo/ = the Scanjo brand kit (BRAND.md is its spec, tokens.json)
ml/                    Python (uv project): data, synthetic generator, training, export
  config/              cards.yaml (class list, geometry), synth.yaml (generator)
  scripts/             make_cutouts, gen_synth, preview_synth, train, predict, export
  labeling/            Label Studio setup, YOLO export, pre-label import
  data/                photos (NOT in git; index in data/manifest.csv)
  models/ runs/ out/   pretrained weights, training runs, generated outputs (gitignored)
app/                   Android Gradle root; module app/, package net.moesli.scan7
  app/src/main/java/net/moesli/scan7/
    scoring/           plain-Kotlin scoring rules (JVM unit tests)
    game/              plain-Kotlin game state + rules (GameState: rounds, bust, close, seating; GameRules per GameKind: who wins, bust, card set, round ender; JVM unit tests)
    skyjo/             (preview, debug only) Skyjo cards −2…12, grid helpers, SkyjoRules (lowest wins at 100, EnderPenalty for the round ender)
    stats/             plain-Kotlin statistics over past GameStates: computeStats, gameHighlights, Rewind story cards (docs/dev/STATS.md; strings in strings_stats.xml; JVM unit tests)
    data/              Room DB (entities, DAOs), GameRepository (Flows + actions), AppGraph container
    camera/ detection/ CameraX preview, detector, overlay
    ui/nav/            app navigation: Navigation 3 (NavDisplay in AppNavHost; @Serializable Route keys, pure Stack ops, NavMotion fade-through transitions, a back swipe follows the same fade; Home is the start screen)
    ui/stats/          Stats, player page, Home card, Game over race + highlights (Canvas charts), Rewind story + share as image (StoryShareProvider)
    ui/solo/           Home → Solo challenge setup (one player, game, Brutal mode, target → Start; SoloSetupLogic plain Kotlin)
    ui/round/          Round screen + RoundRoute/RoundController (snapshot → RoundUiState, actions → repository)
    training/          "Save scans for training" (JPEG + JSON sidecar via MediaStore; setting, default on in debug builds, always off in release)
    debug/             debug menu (Detector: live camera, detect from photo, model/backend info · Training data: save-scans toggle · Games: "Skyjo games (preview)" toggle · Connection log: the Nearby file log), hidden: tap the Home wordmark 5× (debug builds only, BuildConfig.DEBUG; TalkBack action "Open debug menu"); the scan-flow demo has no menu entry (only the debug_scan_demo / debug_scan_photo hooks)
    ui/about/          About & licenses (Home: tap the version footer): version, AGPL + source link, privacy link, third-party notices (static list; texts from LICENSE + docs/third_party/ copied into assets at build time)
    ui/theme/          Scan7 theme, colors, fonts, wordmark; Palettes (light + dark each, brand palette in src/<brand> BrandTheme.kt), ThemeSettings (Home ⋮ → Theme)
    ui/text/           UiText (string ids for plain-Kotlin text), GameText (card/avatar names), AppLocales (app language)
    multiplayer/       (beta) plain-Kotlin multi-phone protocol: GameAction, Host/ClientSession, GuestRules, FakeNetwork; nearby/ = Nearby adapter on an owned ConnectionsApi (+ permissions, QR link)
    share/             SharePolicy: when radio + notification run (plain Kotlin, MULTI_DEVICE.md §4.9); ShareRuntime: the phone's sessions on one thread, host store = GameRepository.applyLocal, guest = read-only joined copy; RadioSupport (src/play: Nearby + ShareService, the default build; src/foss: none, -Pscan7.foss=true)
    ui/share/          share sheet (QR), claim sheet, Join screen (QR reader), permission request, save players
  app/src/play/        (default build; src/foss/ = no radio) GmsConnectionsApi, Radio + ShareService, Nearby permissions + scan7:// / scanjo://join manifest
  app/src/mptest/      (play DEBUG builds only, never release / foss) multiplayer test radio over TCP + the harness's remote control (MpTestReceiver); tests in src/mptestTest (device scenarios + TCP JVM tests)
  app/src/scan7/, app/src/scanjo/   brand pieces (Brand object: games, join scheme, theme mode; ui/theme/BrandTheme.kt: colors, M3 scheme, display font, AppIcon; scanjo/res overrides icon, name, window theme, app-naming strings)
  app/schemas/         exported Room schemas (committed; bump the DB version + add a migration on change)
```

## Commands

### ML (`cd ml` first; `uv sync` once)
```sh
uv run python scripts/make_cutouts.py                 # stage 1: cards_flat -> out/cutouts (+ --measure, --debug)
uv run python scripts/gen_synth.py --count 5000 --seed 1 --workers 10   # stage 2 -> out/synth
uv run python scripts/preview_synth.py --split val --grids 2 --full 5   # -> out/synth_preview
uv run python scripts/train.py --data out/synth/dataset.yaml --name synth_v1   # YOLO26n on MPS
uv run python scripts/train.py --data out/mix/dataset.yaml --model runs/synth_v1/weights/best.pt --name ft_v1
uv run python scripts/predict.py runs/synth_v1/weights/best.pt data/real_photos/train --out out/pred/v1/train
uv run python scripts/import_app_scans.py           # pull app training scans from the phone -> real_photos (split by whole game night, scripts/splits.py), LS sync; train: auto-accept if the detections match the cards the user confirmed, else pre-label + hint; test: hint only
uv run python scripts/check_splits.py               # no table in both train and test (exit 1 if so): after every import, before building a mix or evaluating; --write-clean DIR = clean test lists; new images: scripts/splits.py plan
uv run python -m unittest discover -s tests         # Python unit tests (ml/tests)
uv run scripts/export.py runs/synth_v1/weights/best.pt  # own PEP 723 env: NOT `uv run python`; installs into app assets
```
The app's `model.tflite` is **not in git** (gitignored, ~10 MB per version): after a fresh clone, `cd app && ./gradlew downloadModel` (released model from `app/model.properties`, SHA-256 checked) or run the export once before building the app. With a Vengeance has its own model in `assets/vengeance/` (`export.py --cards config/cards_vengeance.yaml --asset-dir vengeance`); without it the app builds, and Vengeance is typed in only.
Debug-only app hooks (debug builds): `adb shell am start -n net.moesli.scan7/.MainActivity --es debug_photo /data/data/net.moesli.scan7/files/x.jpg [--ez debug_cpu true]`
(copy the photo in with `adb push x.jpg /data/local/tmp/ && adb shell run-as net.moesli.scan7 cp /data/local/tmp/x.jpg files/`).
`--es debug_scan_demo camera|next|edit|bust|flip7|empty` / `--es debug_scan_photo <path>`: the scan flow with a fake player (demo screen, no menu entry).
`--es debug_game_photo <path>`: every camera scan in the real game flow opens the review on that photo (emulator end-to-end tests).
`--es debug_seed p3|p6|p8|p10|gameover|history|solo|solo_over|tie|many|stats|race8|race10 [--es debug_open home|players|newgame|newgame_options|seating|solo_setup|game_players|round_table|round_list|sheet_open|sheet_done|adjust_dialog|manual|review|camera|scoreboard|gameover|round_joined|round_menu|round_joined_menu|stats|player_stats|story|story_night|story_all]`: **wipes the app's DB**, stores 10 players + one deterministic game (round 6 running with scored/bust/open, leader, long name; or game over; `history` = p6 + five past games for the Home history; `solo` = Philip alone in round 4 + two past solo games (9 / 8 rounds to 200), `solo_over` = that game reached 200 in 7 rounds (new best); `tie` = 3 players, Philip and Anna tied at 210, round 6 is one more round; `many` = 40 stored players with accents and look-alike names, four past games (so RECENT has content) and a running 4-player game; `race8` / `race10` = one finished game of 8 / 10 players (use with `gameover`, `story`); `stats` = 20 invented past games on five fixed game nights, 8 players, no running game: use it with `home`, `gameover`, `stats`, `player_stats`, `story` (Rewind of the last game), `story_night`, `story_all`) and opens that screen (`debug/DebugSeed.kt`; sheet_*/adjust_dialog open the table, the matrix script taps; review scans `files/screen_review.jpg`; round_joined = the game as a guest's joined copy, table view; round_menu / round_joined_menu = the round menu page over the round / that joined copy; New game: newgame = step 1 players, newgame_options = step 2 game + options with the seated players picked, seating = step 3; game_players = round menu → Players of the running game; solo_setup = Home → Solo challenge setup, with `solo_over` showing Philip's best).
**Screenshot matrix** (use a `.shots` install on emu-1 + emu-3 only): `scripts/screen-matrix.sh --install` writes `out/screens/<WxH@dpi x font>/<scenario>_<screen>.png` and the contact sheets `out/screens/sheet_<scenario>_<screen>.jpg` (14 profiles: phones 16:9…21:9, foldable inner, tablet, font 1.3/2.0; filter with `PROFILES=… SCREENS=… DEVICES=…`; resets wm size/density/font_scale at the end).
Debug menu toggle "Save scans for training" (debug builds only, default **on**; release builds never save) saves every shutter photo to `/sdcard/Pictures/Scan7 Training/scan7_<ts>.jpg` and `/sdcard/Documents/Scan7 Training/scan7_<ts>.json`; the outcome is `null` until confirmed (`adb pull "/sdcard/Pictures/Scan7 Training"`); cards the user left out on the review are `"excluded": true` per detection and in `outcome.excluded`.
Release: `./gradlew assembleRelease` / `bundleRelease` (minified; signed only when the upload key is set in `~/.gradle/gradle.properties` `scan7.upload.*` or `SCAN7_UPLOAD_*` env, else unsigned; `-Pscan7.idSuffix=.p` works for release too). versionCode = git commit count, versionName = `scan7.versionName` in app/gradle.properties (docs/dev/RELEASE.md). The build fails early (`checkModelAsset`, before preBuild) if `assets/model.tflite` is missing.
Changelog ([tenzir-ship](https://github.com/tenzir/ship), from the repo root): `uvx tenzir-ship add --type feature|change|bugfix|breaking --title "…" --description "…"`, `uvx tenzir-ship validate`, preview `uvx tenzir-ship show unreleased --release --markdown`; cutting a release: docs/dev/RELEASE.md § Changelog.

### Training on mini (`ssh pmo@mini`, NixOS, CPU only; details in `~/scan7-ml/README-mini.md` there)
mini has no Intel GPU compute runtime (no XPU), so it trains on its 16 CPU cores. Its env is separate
(`~/scan7-ml/.venv`, Python 3.13, `requirements-mini.txt`); don't `uv sync` there. Dataset yamls on mini use `/home/pmo/scan7-ml` paths.
```sh
rsync -a --exclude '*.cache' ml/out/<dataset>/ pmo@mini:scan7-ml/out/<dataset>/   # data up (then fix `path:` in its yaml to /home/pmo/scan7-ml/...)
rsync -a ml/scripts/ pmo@mini:scan7-ml/scripts/                                     # keep scripts identical
ssh pmo@mini 'cd ~/scan7-ml && . ./env-mini.sh && nohup nice -n 10 python scripts/train.py --device cpu ... --name <name> > train_<name>.log 2>&1 &'
ssh pmo@mini 'tail -n 3 ~/scan7-ml/runs/<name>/results.csv; tail -c 400 ~/scan7-ml/train_<name>.log'   # check
mkdir -p ml/runs/<name>/weights && rsync -a pmo@mini:scan7-ml/runs/<name>/ ml/runs/<name>/          # weights + results back
```
Resume an interrupted run: `scripts/train.py --resume runs/<old>/weights/last.pt --data <abs yaml> --device cpu --name <new>`.

### Labeling (from the repo root; Label Studio is a separate `uv tool`)
```sh
ml/labeling/start.sh                                          # http://localhost:8080
uv run --project ml python ml/labeling/setup_projects.py      # create projects / sync photos
uv run --project ml python ml/labeling/make_config.py         # regenerate label config from cards.yaml
uv run --project ml python ml/labeling/export_yolo.py         # -> ml/out/real/{train,test}
uv run --project ml python ml/labeling/ai_review.py prepare|upload --split train|test   # AI-assisted labeling of unlabeled tasks (review sheets -> decisions.json -> annotations marked as AI-labeled)
uv run --project ml python ml/labeling/import_predictions.py ml/out/pred/v1/train/labels --model-version v1   # train project only
```
Prefix any of these with `LS_GAME=skyjo` for the Scanjo projects (**scanjo train** / **scanjo test**, photos in `ml/data/skyjo_real/`, classes from `cards_skyjo.yaml`, output in `out/*_skyjo`).

### Android (`cd app`)
```sh
export JAVA_HOME="$HOME/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export PATH="$HOME/Library/Android/sdk/platform-tools:$PATH"   # adb
./gradlew assembleDebug            # build
./gradlew testDebugUnitTest        # JVM unit tests (scoring etc.)
ANDROID_SERIAL=<serial> ./gradlew -Pscan7.idSuffix=.uitest connectedDebugAndroidTest   # instrumented: DB/migrations + Compose UI flow tests (ui/flow/*FlowTest: real AppNavHost on an in-memory DB via AppGraph.overrideForTests, synthetic capture instead of the camera; ~1 min)
scripts/release-tests.sh           # release suite (from the repo root; androidTest ui/e2e, @ReleaseTest, ~170 game-rule UI scenarios, ~13 min managed / ~45 min on a mini emulator): Gradle Managed Device pixel6Api34Atd (= ./gradlew -Pscan7.releaseTests=true pixel6Api34AtdDebugAndroidTest); before a release, not per commit. Mini emulator: scripts/release-tests.sh --device localhost:556x [Class …] (class by class). Bugs it found: docs/dev/TEST_FINDINGS.md
./gradlew lintDebug                # lint
./gradlew installDebug             # install on the connected phone
ANDROID_SERIAL=emulator-5554 ./gradlew -Pscan7.idSuffix=.b installDebug   # parallel agents: side-by-side copy on the shared emulator. ALWAYS set ANDROID_SERIAL: installDebug otherwise installs on every device incl. the user's phone
./gradlew -Pscan7.foss=true assembleDebug   # without Play services (no multiplayer; F-Droid). The flavorless default is the Play build with Nearby (Share / Join, BETA); same task names
./gradlew -Pscan7.brand=scanjo assembleDebug   # Scanjo (Skyjo score counter, net.moesli.scanjo): own icon, name, Sky Day/Night theme, Fredoka, Skyjo only; same task names, combines with -Pscan7.foss / idSuffix
./gradlew -Pscan7.flavors=true assemblePlayDebug assembleFossDebug   # instead: both flavors `play` (default) + `foss` (tasks get the flavor name)
adb logcat -s Scan7Nearby Scan7Frames   # multiplayer field test: every Nearby call/callback + every game message as JSON
adb shell run-as net.moesli.scan7 cat files/logs/nearby_log.txt   # debug builds: the same lines with timestamps kept in a file (2 MB + 1 old; Debug menu → Connection log: view/share/clear)
./gradlew --stop                   # stops ALL Gradle daemons of this version on the Mac, incl. other agents' running builds: only when no other agent is building
```
**Multiplayer release suite** (docs/dev/MULTI_DEVICE.md §11, findings in docs/dev/TEST_FINDINGS.md): two emulators play real shared games over the debug build's **TCP test radio** (host listens on 47070; `adb forward`/`adb reverse` connect them, also through the mini tunnels), driven from the JVM (control receiver + UI Automator; extra phones are JVM `ClientSession`s over TCP). Only emu-1 + emu-2, `.tcp` install:
```sh
scripts/mp-tests.sh --install            # build + install on localhost:5561 (host) + 5563 (guest), run all device scenarios (~60–75 min)
scripts/mp-tests.sh JoinDeviceTest       # one class (or 'ClaimDeviceTest.two*'); evidence of failures: app/app/build/mptest/<Test>/<method>/
scripts/mp-tests.sh --uninstall          # remove the .tcp app and the adb forward/reverse again
adb shell am broadcast -f 0x20 -n net.moesli.scan7.tcp/net.moesli.scan7.mptest.MpTestReceiver --es op state   # what a phone sees (JSON); ops: MULTI_DEVICE §11
```
The test phone (Pixel 10 Pro) is connected over **wireless debugging** (adb-tls-connect via
mDNS); `adb devices` should list `adb-…._adb-tls-connect._tcp`. If it is missing, re-enable
Wireless debugging on the phone (pair once with `adb pair <ip>:<port>`). Only one agent should
drive the phone at a time.

### Emulators on mini (headless, API 37 x86_64 Google APIs, 1080×2400, 2 GB RAM)
Three emulators run on mini and are tunneled to the Mac over SSH: serials **`localhost:5561` =
scan7-emu-1, `localhost:5563` = emu-2, `localhost:5565` = emu-3**. Use **one emulator per agent**
(pick a free one, don't share), and **always** set `ANDROID_SERIAL=localhost:556x` for every
`adb`/`./gradlew installDebug`/test command. **Never use the user's phone** (`adb-…` /
`192.168.178.26`) unless told to.
```sh
scripts/mini-emulators.sh start      # boot on mini (if needed), open tunnels, adb connect (idempotent)
scripts/mini-emulators.sh status     # remote state + tunnel + adb
scripts/mini-emulators.sh tunnel     # only reopen tunnels / reconnect adb (e.g. after `adb kill-server`)
scripts/mini-emulators.sh stop       # adb disconnect, close tunnels, stop the emulators
ANDROID_SERIAL=localhost:5561 ./gradlew installDebug
```
On mini: `~/android/emulators.sh start|stop|status` (SDK via Nix in `~/android`, logs in `~/android/logs`).
The emulators run at nice 5 next to training; idle they cost ~1.5 cores in total. The app data persists across restarts.

## Hard rules
- **Class order is fixed** by `ml/config/cards.yaml` (ids 0–22 = YOLO class ids = app labels). Never reorder.
- **Photos are not in git** (`ml/data/`, index `ml/data/manifest.csv`, both local only). Some show personal info: never upload, share, paste or send any of them anywhere.
- **The real test set** (`ml/data/real_photos/test`, Label Studio project "scan7 test") is never used for training and never pre-labeled.
- **Never stop or kill running training jobs** (or their python processes); don't touch `ml/runs/` of a running job.
- **No Ultralytics Platform.** Never use `ul cloud`, `ul://` datasets or models, or set `ULTRALYTICS_API_KEY`: training and export stay local (the `yolo-export` skill suggests the Platform first; ignore that).
- **Release suite** (`ui/e2e`): scenarios check the rules and the spec, never what the app prints. An app bug found there keeps its test, gets `@KnownBug("F-n")` and a row in docs/dev/TEST_FINDINGS.md; don't change a test's expected value to make it pass. The connected task skips `@ReleaseTest` unless `-Pscan7.releaseTests=true` is set.
- **Instrumented tests** (`connectedDebugAndroidTest`): always with `ANDROID_SERIAL` set, and **never** with `-Pandroid.experimental.androidTest.builtin_test_platform=true` (that runner ignores ANDROID_SERIAL and installs/runs on every device, the user's phone included). Uninstall your `.suffix` copies when done. On `localhost:556x` serials AGP 9.4 always reports "There were failing tests" (serial-encoding bug): read `app/app/build/outputs/androidTest-results/connected/debug/*.xml` or run `adb -s <serial> shell am instrument -w -e class <Test> net.moesli.scan7.<suffix>.test/androidx.test.runner.AndroidJUnitRunner`. The 2 GB mini emulators can OOM-kill a test run (empty `<failure>`, missing tests): free memory (uninstall stale copies) and rerun.
- The Mac has **16 GB RAM**: keep memory use modest (one Gradle build at a time, moderate `--workers`/`--batch`, stop daemons when done).
- Android Studio may hold `.git/index.lock` briefly: **retry** the git command, never delete the lock.
- Don't commit secrets. `ml/labeling/ls_data/` (DB, credentials) is private and gitignored. The release upload keystore and its passwords stay outside the repo (`~/.gradle/gradle.properties` or env).
- **Every user-visible app change gets a changelog entry** (`uvx tenzir-ship add`, written for players, together with the change); released files under `changelog/releases/` are never edited.
- Commits: the coordinating session commits each reviewed, finished step locally (approved by the user; no pushing without asking). Agents working in parallel (helpers of the coordinating session) don't commit; they report their changed files.

## Decisions log
| Date | Decision |
|---|---|
| 2026-10-18 | Detector: **Ultralytics YOLO26n** (AGPL; fine because the app is personal/open source; a commercial release needs an Ultralytics license or an Apache-licensed model). |
| 2026-10-18 | The app scans **one player's row per scan**; neighbouring rows may be partly visible. |
| 2026-10-18 | Android **minSdk 29**; Kotlin + Jetpack Compose + Material 3; CameraX; LiteRT. |
| 2026-10-18 | **Dark brand theme always** (no light variant, no dynamic color); brand colors override Material defaults. *Superseded 2026-10-25 (selectable themes).* |
| 2026-10-18 | **Design handoff adopted** (design/DESIGN_HANDOFF.md): custom components, no Material default look; DM Mono for all text except Unbounded where specified; players = palette color + initial (max 10; now avatars, see below); table view with free card positions + list view; one-tap bust with undo; "Scan next" opens the next open player's camera (it chained cameras until 2026-10-25, see below); end of round reuses the table/list layout. Ask the user before deviating from the handoff. |
| 2026-10-18 | **Navigation.** A small self-made back stack (`ui/nav`, routes saved as strings via rememberSaveable), no navigation-compose. List-view arrange drop **swaps** the two players (`GameState.swapSeats`). Default table positions: one ellipse 0.485 × 0.5 in `game/Seating.kt`. |
| 2026-10-18 | **Languages: English (default) + German**, Android string resources (`values/`, `values-de/`), follows the system language + per-app language setting (`locales_config`). German: "BUST" → **"RAUS"**; card names stay as printed (Freeze, Flip Three, Second Chance, Flip 7). |
| 2026-10-18 | **Platform audit adopted** ([docs/dev/PLATFORM_AUDIT.md](docs/dev/PLATFORM_AUDIT.md)): batches A (components/theme/manifest/deps) → B (round/scan/camera) + C (setup/sheet/data/debug) in parallel → D alone later: **switch to Navigation 3**. Screen stays on in the camera **and the round screen**. Sheets close with their slide-down animation before running the action (Save, Delete, menu items). |
| 2026-10-18 | **Confirmations.** One `Scan7ConfirmDialog` (centred, never inline in a sheet; Cancel + action; 400 ms arm delay instead of press-and-hold); destructive = **warning style** (text-colour outline + ⚠), never cyan or bust magenta. Catalogue in `ui/components/Confirmations.kt` + docs/dev/APP_FLOW.md. Round menu = M3 list + segmented settings (Entry). |
| 2026-10-18 | **int8 (milestone 5).** `export.py --int8 static_e2e` keeps [1,300,6], same accuracy, 3 MB; on the Pixel GPU no faster than fp32 (~70 ms), so the app ships **fp32** for now; int8 kept for CPU-only devices / smaller APK. Report: ml/out/export/INT8_REPORT.md (not in git). |
| 2026-10-18 | **Multi-phone play.** Google Nearby Connections (P2P_STAR, host-authoritative, QR join), fully local, no online service. Spec in [docs/dev/MULTI_DEVICE.md](docs/dev/MULTI_DEVICE.md): host shares by QR, guests pick who they are + whom they scan, guests only edit their own entries of the running round, no totals / round ending; Play services OK (Play build), guests keep a "joined" history copy. Merged as beta on 2026-10-19 (below). |
| 2026-10-18 | **App flow agreed.** The spec is in [docs/dev/APP_FLOW.md](docs/dev/APP_FLOW.md). Players are stored locally (no groups) and the user selects who plays. Scanning uses the **shutter button only** (no auto-capture). Bust shows in magenta **plus** the word. The game ends only after a full round is scored, and the highest total wins. |
| 2026-10-18 | **Total adjustments** ("Adjust total" in the player sheet): own table `score_adjustments` (DB v3, AutoMigration 2→3, MigrationTest in androidTest), counted in `GameState.totals`; no scoreboard row, only a "±" mark on the total (superseded 2026-10-25: a "±" row above TOTAL with each player's sum, tap lists the edits). |
| 2026-10-18 | **Player avatars** (design/avatars/AVATARS.md): `Avatar(face, pattern, color)` ids on the player (DB v4, manual `MIGRATION_3_4` in data/Migrations.kt: old palette index → nearest catalog color, face + pattern seeded by player id; MigrationTest 3→4 and 1→4); `PlayerAvatar` replaces the initial token everywhere; colors may repeat within a game (editor dot hint, no New game blocking). Debug menu → Avatars shows the kit examples. |
| 2026-10-18 | **Open source under AGPL-3.0** (LICENSE; because of Ultralytics YOLO). Release config: upload-key signing from `~/.gradle/gradle.properties`/env (never in git), versionCode = commit count, debug menu + training-scan saving debug-only, static About & licenses screen, model as a GitHub release asset (`downloadModel`, SHA-256 pinned in app/model.properties). Checklist: docs/dev/RELEASE.md. |
| 2026-10-18 | **Card-look variants without a photo** go to `ml/data/cards_extra/<class>_<desc>.png` (rectified RGBA 600×832; English `00_en_rainbow`, `back_en` cut from the render `paste_773e114e` by `scripts/extract_en_variants.py`); `make_cutouts.py` copies them to `out/cutouts/<class>_<n>` (map in `out/cutouts/sources.yaml`), pick rates + banner box in synth.yaml `variants`. Web test stems listed in **`ml/data/web_test/exclude.txt`** (the render and its small copy `paste_80304d69`) are training sources and must be skipped by every evaluation. |
| 2026-10-18 | **Card size = largest that fits** the real table area (Large → Medium → Compact, then `tableCardScale`), not player count (`ui/round/RoundLayout.kt`); deviates from the handoff on purpose (user: 6 players on a tall phone = Large). List rows: Regular only when all rows fit **without scrolling** (8 players on 411×914 dp = Compact). |
| 2026-10-19 | **Shipped model is ft_v5 @ 800 px** (fp32; `MODEL_INPUT_SIZE = 800`). It has the best "fully correct" rate on both test sets (DE 20/29, EN web 19/47 vs ft_v1 19/29, 11/47). It has ~1.5× the 640 px inference cost (~105 ms est. on the Pixel GPU). ft_v4 @ 800 is the close runner-up. Report: ml/out/eval/OVERNIGHT_REPORT.md (not in git). |
| 2026-10-19 | **Multiplayer merged as beta** (Nearby, [docs/dev/MULTI_DEVICE.md](docs/dev/MULTI_DEVICE.md)): the Play build is the default, `-Pscan7.foss=true` builds without Play services (no multiplayer); runtime permissions asked only on Share / Join, incl. precise location (required by Nearby discovery, never read or stored). |
| 2026-10-19 | **Skyjo (preview, branch feature/skyjo).** Plan: one repo, shared modules, a second app "Scanjo" later; first Skyjo as a second `GameKind` in Scan7 behind the debug toggle (release builds never offer it). `GameRules` per game (highest/lowest wins, bust, card set, round ender); Skyjo = sum of the 3 × 4 grid (columns of three are removed on the table before scoring), lowest wins, ends at 100; the round ender is asked on closing the round and penalised per game (`EnderPenalty`: Official = ×2 if not strictly lowest and > 0 · Always ×2 · Crazy ×2 = double the round's highest · Off). No Skyjo detector yet: cards are typed into the grid (or "Total only"). DB v7; wire fields with defaults, protocol stays 1 until Skyjo ships. |
| 2026-10-19 | **Scanjo brand** (brand/scanjo/, user's kit): the same app module built with `-Pscan7.brand=scanjo` (app ID `net.moesli.scanjo`, join scheme `scanjo://`), not a separate module yet. Shared screens read only the theme tokens; each brand's `BrandTheme.kt` maps its palette onto `Scan7Colors` (Scanjo: Sky Day light by default, Sky Night in dark mode; Scan7 stays always dark). Scanjo offers Skyjo only. Kit rules not followed yet: ✓ is still the font glyph, the scoreboard marks penalties with "*" + legend instead of a "×2 PENALTY" tag, no "LOWEST" badge. |
| 2026-10-19 | **Navigation 3** replaces the self-made back stack (audit batch D, #4/#5/#13; supersedes the 2026-10-18 navigation row, the swap/seating parts stay): `NavDisplay` on a `NavBackStack<Route>` saved with the sealed `Route` serializer (`rememberSerializable`, no reflection), entry decorators for saveable state + a ViewModel store per entry. Each `stateKey` is at most once on the stack (pushing an existing one goes back to it); every route has its own key (the "Scan next" chain that shared one is gone, 2026-10-25). Subtle transitions + in-app predictive back (`ui/nav/NavMotion.kt`), none between two camera screens. Still no ViewModels: DB writes stay on `AppGraph.appScope` (`outlivingUi`); add an entry-scoped ViewModel only where it clearly simplifies a screen. No Hilt/Koin. |
| 2026-10-20 | **Flip 7: With a Vengeance** is a second game in Scan7 (New game: Flip 7 \| With a Vengeance; `GameKind.VENGEANCE`). One `Card` enum for both (Vengeance cards appended after the 23 Flip 7 classes, never reorder), `Deck` = each game's cards, one `scoreRow` for both (÷2 rounded down before the minus cards, Flip 7 bonus, floor 0; Lucky 13 allows a second 13; The Zero: 0 unless the row is a Flip 7, then as usual). Typed in until its own detector exists (`GameRules.hasDetector`); Brutal mode: see 2026-10-25. Multiplayer protocol v1 has not shipped: it changes without a version bump until it does. |
| 2026-10-20 | **Whole-frame camera preview + row grouping** (deviates from the handoff's full-bleed camera; user-approved). The scan camera shows the full 4:3 frame letterboxed (`ContentScale.Fit`, top-aligned under its own header area, bars in ground; boxes with the matching `DisplayMapping`), so the preview = detector input = review photo = training JPEG (the old FILL_CENTER crop hid ~13 % per side on tall phones, and neighbours' cards there got scored). Neighbours' cards are left out by **row grouping** (`detection/RowGrouping.kt`: link gaps ≤ 0.4 × median card size; main group = most cards; other groups left out if at the border (≤ 1 %) or > 1 median size away), not by size cutoffs or border margins (field data: those remove own cards). The review starts with them left out (tap to bring back); best-frame choice and "cards seen" count only the main group; training sidecar `"auto_excluded"` per detection. |
| 2026-10-21 | **With a Vengeance scans with its own detector** (supersedes "typed in until its own detector exists" in the 2026-10-20 row): `DetectorModel` per deck (FLIP7 = assets root, VENGEANCE = `assets/vengeance/`, 28 classes from `ml/config/cards_vengeance.yaml`); `DetectorHolder` keeps one model loaded and swaps on demand; the training sidecar's model version names the model used. Model `ft_veng4` (veng_synth_v1 from ft_v5 on synth, fine-tuned for the 4 with the user's scans). Scoring follows the rule book: the floor at 0 comes **before** the +15 Flip 7 bonus; the formula shows it (`→ 0`) and "The Zero → 0". |
| 2026-10-25 | **Multiplayer identity** (docs/dev/MULTI_DEVICE.md rules 27–29): each phone has **My profile** (name + avatar + random profile id, settings key `my_profile`; asked once before the first Join, Home ⋮ → My profile). `hello` carries it; the host claims a seated player aliased to it or with the same name at once, else the guest picks **Add me to the game** (new player in the running round + the host's list) or **I'm one of these** (stored as an alias). Aliases on the host (`player_aliases`), `games.hostProfileId` / `guestProfileId` (DB v10). The QR carries the app id + protocol (`a=`, `v=`): another app / build / protocol is explained at once (`JoinCompat`) instead of searching. "Save players to my list" also in the joined round menu, Game over and the Home long-press menu. |
| 2026-10-25 | **Selectable themes** (supersedes "Dark brand theme always", 2026-10-18): Home ⋮ → Theme (sheet: mode System / Light / Dark + palette swatches, applies at once, stored in prefs `app_theme`, `ui/theme/ThemeSettings.kt`). Palettes (`ui/theme/Palettes.kt`), each light + dark: the brand's own first and default (Scan7 "Deep Cyan" = the old dark look + a new light variant; Scanjo "Sky" = Sky Day / Sky Night), then the shared Forest, Sunset, Graphite, Lagoon, High contrast. Defaults unchanged: Scan7 = Deep Cyan + Dark, Scanjo = Sky + System (`Brand.DEFAULT_THEME_MODE`). Every palette: text/muted ≥ 4.5:1 on ground and surface, bust magenta (hue 300–345°) + word/icon, the brand's scan box + white outline (`PaletteContrastTest`). Bar icons + window background follow in MainActivity; the splash stays the brand default. Still no dynamic color. Home: "Join a game" is a full-width outlined button under New game (multiplayer builds only). |
| 2026-10-25 | **Brutal mode for With a Vengeance** (EN "Brutal mode", DE "Mega-Fies-Variante"): three separate per-game options on New game (`BrutalOptions`: negative points · minus cards against busted players · Flip 7 "−15 for someone else"; the main switch turns all on, each can be turned off), stored with the game (DB v8, AutoMigration 7→8) and in the snapshot (wire fields with defaults, protocol stays 1), shown in the round menu and scoreboard. Scoring via `RowRules` in `scoreRow` (no floor; a bust scores −minus cards). A one-tap bust gets its minus cards in the player sheet (`SetBustMinus`); a Flip 7's choice is a dialog on saving, stored as `PlayerResult.bonusTarget` (`points` keep the +15, `GameState.roundPoints` moves it: giver −15, target −15, scoreboard "†"). The Zero without a Flip 7 makes the cards 0; with "negative points" the minus cards still count (`0 − 4 = −4`, user 2026-10-25). Spec: docs/dev/APP_FLOW.md § Brutal mode. |
| 2026-10-25 | **Solo challenge + "On a tie"** (Flip 7 + With a Vengeance; Skyjo unchanged). Solo: `GameRules.minPlayers` (1; Skyjo 2), a one-player game ends at the target; Game over shows "200 in N rounds" and the best of the player's earlier solo games at the same game + target (`game/Solo.kt`, computed from the history, no own table); solo seat at the bottom; sharing stays available. On a tie: per-game `TieRule` on New game, **One more round** (rule book, default for new games) \| Shared win; stored with the game (DB v9 `games.onTie`, AutoMigration 8→9, older games = SHARED_WIN) and in the snapshot (`GameDto.onTie`, protocol unchanged). A tie at the end keeps the game going with everyone (`isOver` false, `isTieBreak`), with a snackbar + cyan strip "Tie! One more round"; "End game" still ends it with shared leaders. Spec: docs/dev/APP_FLOW.md § Solo challenge, § On a tie. |
| 2026-10-25 | **No scan direction, no "After a score".** Saving a score (review OK, manual Save, Confirm bust, the camera's Bust tap) **always returns to the table**; the "Next player" chain into the next camera, the split OK ▾ and the round menu's "After a score" are gone, and so is "Scan direction" (↻ / ↺): "Scan next" on the table opens the next open player in **seating order** (`GameState.nextOpenPlayer`, `ScanOrder.next`). The old `after_scan` / `scan_direction` rows in the settings table are simply ignored (no schema change). **"Start next round automatically" is on by default** (`auto_next_round` unset = on; a stored "false" stays off). Sheets (`Scan7BottomSheet`) keep below the status bar: the top inset is on the sheet's outer layout, not M3's offset-dependent content inset (that made tall sheets jump and hid their last row). |
| 2026-10-25 | **Solo challenge is its own thing** (user: "less cluttered"; supersedes the New game part of the "Solo challenge and On a tie" row): New game is for 2–10 players in every game (`NEW_GAME_MIN_PLAYERS`, no solo hints); Home has a row "Solo challenge" \| "Join a game" BETA (equal outlined halves; one alone = full width; Scanjo has no solo game, so no button) under Players \| New game. Solo setup = one screen (`ui/solo`, `Route.SoloSetup`): player (My profile's / last solo player, "Change"), game, Brutal mode, target, Start → round screen; no seats, no On a tie. Solo games are still recognised as one-player games (`GameState.isSolo`); `GameRules.minPlayers` stays 1 for Flip 7 / With a Vengeance. |
| 2026-10-25 | **Several games in a row with the same phones** (multiplayer, MULTI_DEVICE rule 30): the host's Game over while sharing has Play again (same game at once) + New game (change first) + Stop sharing, guests follow without a new QR scan; a guest whose player isn't in the next game is asked "Who are you now?"; Stop sharing sends `ended`, so guests' Game over offers New game with these players / Take over as host (that phone shares a new game, the others scan its QR: no automatic hand-over). |
| 2026-10-25 | **Round menu is a page** (user: the tall sheet was buggy, it jumped): ⋮ on the round opens `Route.RoundMenu(gameId)` (`ui/round/RoundMenuRoute.kt` + `RoundMenu.kt`): header ← "Round N" ("Game" once over), the same M3 list rows and SETTINGS, normal scrolling above the navigation bar, back = ← / system back, NavMotion transitions. Settings change in place; End game, lower-target and the guest's Leave game confirm on the page; Scoreboard / Players **replace** the menu on the stack (back = the round); Rearrange, Share and "Who do you scan?" pop back to the round, which acts on a one-shot `RoundMenuRequests` event. Supersedes the "Items that leave the sheet slide it down first" part for this menu. |
| 2026-11-23 | **Stats, highlights and Rewind** ([docs/dev/STATS.md](docs/dev/STATS.md)): computed from the past games, no DB change. Home card → Stats (podium, bust rates, records, player pages), Game over race chart + highlights, tap-through "Rewind" story (game / last night / all games). Rounds of abandoned and solo games count, wins only finished games with others, joined copies not at all. Charts are Compose Canvas (no library); identity never by color alone; story cards share as an image via the share sheet (FileProvider, no permission). |
| 2026-11-24 | **Sharing runs only while it is wanted** (user: the notification was always there; MULTI_DEVICE.md §4.9, replaces the "resumes on app start" part of U12 / Q-3): app start shares, searches and shows nothing; a saved session continues when its game is opened (round, round menu, camera, running scoreboard, Game over; also restored after process death) if a phone was connected or the user shared within 12 h, with the note "Sharing this game again · Details" (share sheet); after that the host is told once "This game was shared · Share again". A finished host game continues by itself for 10 min, with Play again / New game for 12 h (dinner between games needs no new QR; opening Game over never deletes the row). In the background sharing pauses when nobody was connected for 30 min (never with a phone connected), a guest without its host after 10 min (outbox kept); a pause never sends `ended`. All decisions in `share/SharePolicy` (plain Kotlin); the service stops itself with the state; idle alarm = `setAndAllowWhileIdle` (no exact-alarm permission). One notification category (`shared_games`), created on app start. Header icon: cyan = really sharing, small count = connected phones. |

## Branding (summary; details in brand/BRAND.md)
- App name **Scan7**; wordmark "scan" in text color + "7" in accent (`Scan7Wordmark`).
- Colors "Deep Cyan" (dark, the default; light variant + other palettes in ui/theme/Palettes.kt): ground `#0A1220`, surface `#15223A`, text `#EEF4FA`, muted `#93A4BC`, accent `#38D6F5`, bust `#FF4F9A`.
  In Compose use `MaterialTheme.colorScheme` (mapped to these) or `Scan7Theme.colors` for brand-only tokens.
- **Bust is magenta, always together with the word "Bust" and/or an icon.** Never use color alone, and never orange or red (card colors).
- **Scan boxes are cyan with a white outline** (`drawScanBox` / `Scan7Theme.colors.scanBox` + `scanBoxOutline`), so they stay visible on the light-blue Freeze card.
- **Unbounded** (Bold/SemiBold) is for the wordmark, big numbers and display/headline text, **DM Mono** for titles, labels and buttons, and the system font for body text. The licenses are in `docs/third_party/`.
- **Never use Flip 7's artwork, fonts, logo or name styling.**

## Code conventions
- **Agent skills** (`.agents/skills/`: navigation-3, camerax, litert-runtime, play-policy-insights, r8-analyzer from android/skills; yolo-export from ultralytics/skills). Add with `npx skills add <repo> --skill <name> --agent claude-code codex`, update with `npx skills update -p`, commit the result with skills-lock.json. AGENTS.md wins over a skill. Ignore their Hilt, Koin, `hiltViewModel()` and ML Kit recipes (we keep `AppGraph` and our own LiteRT model), don't add Truth or MockK without asking, and run play-policy-insights once per Play release, not on every change.
- **Platform first.** Before building a UI behaviour or system feature yourself, use the Android / Jetpack / Material 3 component that already does it (bottom sheets, dialogs, snackbars, drag & drop, pull/scroll, text fields, permissions, haptics, back handling, accessibility actions, photo picker, settings storage …) and **restyle it** with the Scan7 tokens. Write custom code only when the platform can't do it, and add a one-line comment saying why.
- Kotlin/Compose: follow the existing style (4-space indent, trailing commas, `modifier: Modifier = Modifier` as the first optional parameter, small private composables, `@Preview` wrapped in `Scan7Theme`). Use theme colors/typography, no hardcoded colors.
- Game logic (scoring, smoothing, …) is plain Kotlin without Android dependencies, covered by JVM unit tests in `app/app/src/test`.
- **Strings.** No UI text in code. English in `res/values/strings.xml`, German in `values-de/strings.xml`; a larger feature may have its own pair `strings_<feature>.xml` (e.g. `strings_stats.xml`; `XmlStrings` reads them all) (every string, informal "du", BUST → "RAUS", card names as printed; check the length in the tight UI). Compose uses `stringResource` / `pluralStringResource` (`<plurals>` for counts); plain-Kotlin, JVM-tested code returns `UiText` (`ui/text/UiText.kt`: string id + args, `Names`, `Join`) and the screen calls `.resolve()`. Text for `game/` / `scoring/` types lives in `ui/text/GameText.kt`. Tests assert real text via `XmlStrings` (`.en` / `.de`); `HardcodedUiTextTest` fails on literal UI text, lint (`app/app/lint.xml`) on missing translations. Dates and times use locale formats (`android.text.format.DateFormat` skeletons). `debug/` may stay English. The language setting is in the Home ⋮ menu (`AppLocales`: LocaleManager on API 33+, prefs + `attachBaseContext` below).
- Python scripts in `ml/scripts/` run via `uv run python scripts/<name>.py` from `ml/`. They use argparse with sensible defaults, have a module docstring with a usage example, and take paths relative to the `ml/` root.
- Configuration lives in `ml/config/*.yaml`, not in code.
- Keep the stage table and commands in docs/dev/DEVELOPMENT.md current when you change a stage.
