# Release test suite (game rules)

UI scenarios that check the app against the **rules** (rule books, docs/dev/APP_FLOW.md), not against
what the app happens to print. They drive the real app like a browser test: they find buttons by
their text or TalkBack description, tap, type, scan, and read the results back from the screen. Expected
values are worked out by hand in each test, with the calculation in a comment.

Run it before a release. It is too slow (~170 tests: ~13 min on the managed device, ~45 min on a mini emulator) to run after every commit.

## Run

```sh
scripts/release-tests.sh                                  # headless Gradle Managed Device (ATD, API 34)
scripts/release-tests.sh --device localhost:5565          # a running emulator, class by class
scripts/release-tests.sh --device localhost:5565 SkyjoScenarios GameEndScenarios
cd app && ./gradlew -Pscan7.releaseTests=true pixel6Api34AtdDebugAndroidTest    # what the first line runs
```

Every scenario class has the `@ReleaseTest` annotation. By default the connected and managed-device
tasks skip it (instrumentation argument `notAnnotation`). `-Pscan7.releaseTests=true` runs only the
release suite (`annotation`). A plain `am instrument -e class net.moesli.scan7.ui.e2e.<Class>` runs a
class directly. The 2 GB mini emulators can OOM-kill one long run of everything, so run them class by
class.

## Known bugs

If a scenario finds an app bug, the test stays as written and gets `@KnownBug("F-…")`. The bug goes
into [docs/dev/TEST_FINDINGS.md](../../../../../../../../../../docs/dev/TEST_FINDINGS.md) (`F-n` for a bug, `Q-n` for an
open spec question whose scenario expects one reading). The test
still runs. While it fails, the report says `KNOWN BUG F-…`. Once it passes, logcat (`Scan7Release`)
says the bug looks fixed: remove the annotation and close the finding.

## DSL (ScenarioTest)

| Step | What it does (through the UI) |
|---|---|
| `newGame(Game.FLIP7, "Anna", "Ben", target = 150, onTie = …, brutal = …, ender = …)` | Home → New game → tick players → game step → Seats → Start game |
| `soloChallenge("Anna", Game.VENGEANCE, target = 50)` | Home → Solo challenge → pick → Start |
| `seed(…)`, `seedRounds(mapOf("Anna" to 190, "Ben" to null))` | setup shortcut via the repository (`null` = bust), when the UI part is not under test or a target below the UI minimum is needed |
| `type("Anna", N7, N8, PLUS_4, bonus = Bonus.GiveTo("Ben"))` | player sheet → Enter manually (Edit when done) → grid → Save (+ the Brutal Flip 7 choice) |
| `scan("Anna", N7, N7, SECOND_CHANCE, leaveOut = …, expectPoints = 7)` / `scanNext("Ben", …)` | camera → review of a synthetic photo of those cards → OK / Confirm bust |
| `bust("Ben")`, `undoBust("Ben")`, `resetEntry("Anna")` | in-card Bust (sheet on compact cards), toast Undo, sheet → Reset last entry |
| `skyjoTotal("Anna", -3)`, `pickRoundEnder(1, "Anna")` | Skyjo "Total only", "Who ended round N?" |
| `closeRound()`, `nextRound()` | Close round (+ confirmation) or Next round |
| `adjustTotal("Ben", -50, "penalty")`, `removeAdjustment(…, undo = true)` | sheet → Adjust total → Apply / ✕ → Undo |
| `menuTarget(150, confirmLower = true)`, `entryMode(EntryMode.TYPE)`, `endGame()`, `changePlayers(add, remove)`, `openScoreboard()`, `editCell(1, "Anna", points = 22)` | round menu items |
| `restartApp()`, `back()` | process death (saved state restored), system back |
| `expectTotal`, `expectScored`, `expectBust`, `expectBustMinus`, `expectOpen`, `expectLeaders`, `expectProgress`, `expectNextUp`, `expectRound`, `expectGameGoesOn`, `expectGameOver("Anna", "Ben", points = 210)`, `expectStanding`, `expectCell…`, `expectScoreboardTotal` | read the screen (content descriptions) |
| `state()`, `assertStoredTotals(…)` | cross-checks against the stored game |

Notes:
- The manual grid never adds a second copy of a card, so duplicates (busts, Second Chance, a third 13)
  are tested with `scan`.
- `autoNextOff = true` (default) turns "Start next round automatically" off before the app starts, so a
  finished round waits. Auto-next scenarios set it to `false` before `newGame`.
- Avoid names that are prefixes of each other ("Ann" / "Anna"): cards are found by "Name, …".
