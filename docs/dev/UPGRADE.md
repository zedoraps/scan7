# Updating an installed app

People's games exist only on their phones. An update must keep players, avatars, games, rounds,
results, cards, adjustments, settings and table positions, and the stats count the old games too.

## Paths

| Released | Tag | Room DB | Migrations to today (DB 10) |
|---|---|---|---|
| v0.1.0, v0.1.1 | `v0.1.0`, `v0.1.1` | 6 | 6→7→8→9→10 |
| v0.2.0 | `v0.2.0` | 7 | 7→8→9→10 |

DB 1–5, 8 and 9 only ever ran in dev builds; their migrations stay and are tested as well. All
migrations are Room auto-migrations except 3→4 (`data/Migrations.kt`). 6→10 only adds columns and one
table: no stored row or value is rewritten.

| New column | From | Old rows get | Why that is right |
|---|---|---|---|
| `games.kind`, `enderPenalty` | 7 | `FLIP7`, `OFFICIAL` | there was only Flip 7; the penalty is Skyjo's |
| `rounds.endedBy`, `result_cards.slot` | 7 | null | Skyjo only |
| `games.brutal*`, `round_results.bonusTarget` | 8 | off, null | no Brutal mode yet |
| `games.onTie` | 9 | `SHARED_WIN` | how every game ended before the option; `ONE_MORE_ROUND` would turn a finished tie back into a running game |
| `games.hostProfileId`, `guestProfileId`, table `player_aliases` | 10 | null, empty | no profiles yet |

A running game goes on under the rules it was started with (a tie at its target is a shared win).

## Outside Room
- **Settings table:** `view_mode`, `entry_mode`, `multiplayer_device_id` are read as before.
  `after_scan` and `scan_direction` are ignored. `auto_next_round` (unset) means **on** and
  `list_sort` (unset) means Seats on an old install: today's defaults, not stored ones. `stats_since` (unset)
  means every game counts in the stats, `home_banner_paused` (unset) that Home's facts move.
  `save_scans_for_training` never does anything in a release build.
- **Preferences:** `app_theme` is new; without it Scan7 stays Deep Cyan + **Dark** whatever the system
  says (Scanjo: Sky + System). `app_language` (API 29–32; newer Android keeps it), `camera` (zoom) and
  `permissions` are unchanged.
- **Saved multiplayer sessions** (`share_sessions.stateJson`) of v0.1.x / v0.2.0 still read: new fields
  have defaults. One that can't be read starts a fresh session; the game isn't touched.
- **Multiplayer with a phone that isn't updated yet** is refused (v0.1.x / v0.2.0 = protocol 1, today 2),
  and the updated phone says who must update; nothing else changes on either phone
  (`share/ProtocolMismatchTest`):
  - *Updated guest, old host:* the code says `v=1`: "Update Scan7 on the host's phone" before any radio.
    A saved rejoin gets the host's `hello_rejected` instead: the same text as the round's banner, the search
    and the notification stop, the joined copy and scores not yet sent stay. The game opened again in a
    new start of the app tries once more.
  - *Old guest, updated host:* it connects, gets the frozen `hello_rejected` and says "Update Scan7 on this
    phone" (the v0.2.0 app has no earlier check). The host keeps sharing, the phone's claims stay. v0.2.0
    keeps its own "Joined …" notification after a refused rejoin until Leave game (its code, read only).
  - Once both are updated, the guest rejoins the saved session with its claims.
- **The open screen:** Android drops the saved screen state on an update; the app starts on Home with
  the Resume card.

## What can't happen, and what can
- No `fallbackToDestructiveMigration` anywhere: a missing or broken migration **crashes** the app at
  start, in one transaction that is rolled back. The database stays as it was, a fixed update opens it.
- A newer database in an older app (sideloaded downgrade) is refused the same way and kept. Auto Backup
  doesn't restore a newer app's backup into an older app (`restoreAnyVersion` is off).
- Auto Backup and device transfer hold the database and the preferences. A backup of an old version
  restored into a new install is migrated on the first start.
- `net.moesli.scan7` (Play), `net.moesli.scanjo` and every build with `-Pscan7.idSuffix=…` (such as the
  developer's `net.moesli.scan7.dev`) are separate installs with separate data; none updates another.
- A database file that SQLite finds **corrupt** is deleted and made anew by Android (the platform's
  default, also in older versions); only a backup brings it back.

## Rules for a change
1. Never rename, reorder or remove what is stored by name: enum constants (`GameKind`, `EnderPenalty`,
   `ResultStatus`, `ResultSource`, `ViewMode`, `TieRule`), card labels, avatar ids, settings keys,
   `@SerialName`s of game actions and messages. R8 doesn't change them: Room and kotlinx.serialization
   put the names in as string literals.
2. A new column's default must say what the **old** rows played, not what new games default to. The
   same for a missing field of a stored or sent JSON.
3. Never edit an exported schema; a released one's identity hash is pinned in `UpgradeTest`.
4. A rule change must not change a finished game's outcome: store the rule with the game. Two deliberate
   exceptions (decided 2026-10-26; today's app shows them for old games too, nothing stored changes): a
   game ended early before anybody had points has **no winner** (was: everyone "won with 0 points") and is
   missing from games and wins in the stats; `leaders` names the best total also when it is 0 or below
   (was: nobody).

## How it is tested
- `data/upgrade/UpgradeTest` (JVM, every commit): databases of **every** exported schema, filled with
  invented data as that version stored it (`UpgradeFixture`: 40 players, Flip 7, Vengeance, Skyjo, busts,
  ties, abandoned / early / running / joined games, players who left or joined, adjustments, deleted
  players, emoji), opened by the app. Every old row and column is compared; from DB 6 and 7 also players,
  history, totals, winners, the running game (played on to its end), Stats and Rewind, against results
  worked out by hand. Also: a failing migration and a too new database leave the file as it was.
  `resources/upgrade/v0.2.0.db` is a database the minified v0.2.0 build itself wrote, played through its
  UI with invented names (2026-11-24).
- `data/upgrade/StoredFormatsTest` (JVM): the stored names, saved sessions and a protocol 1 snapshot;
  `share/ProtocolMismatchTest` (JVM): phones on protocol 1 and 2 over the fake radio.
- `data/MigrationTest` (instrumented): each single migration on Android's own SQLite.
- `data/upgrade/RealDbUpgradeTest` (skipped without `SCAN7_UPGRADE_DB`): a private copy of a real
  database, up from its own version or from today's data written back into the old schemas. Prints
  counts only.

By hand on 2026-11-24 (main at ac20767 + the `onTie` default, minified release builds with one throwaway
key, API 34 ATD emulator): v0.1.1 → main and v0.2.0 → main over the app open on a running game (the fixture
database put in as root), v0.2.0 → main after playing through its UI (German, Entry: Type, list view), the
same with the app killed in the background, and a `bmgr` backup of v0.2.0 restored into a fresh new
install. Databases pulled and compared: 0 rows lost or changed; history, Stats, scoreboard and the running
game as worked out by hand; no crash. Real databases (counts only): a v7 Scanjo database up to 10 and a
v10 one through 6, 7, 8 and 9: 0 different rows. Not run: v0.1.0's own build, API levels other than 34,
Scanjo release builds, two phones on different versions.

A new DB version is covered at once: the tests start from every schema JSON. `UpgradeTest` then asks what
each new column says about old rows (extend `since7`); extend `UpgradeFixture` with rows that use it.

## Before each release
1. `./gradlew testDebugUnitTest`, and `MigrationTest` on a device.
2. Put the version and its DB into *Paths*, its schema's identity hash into `UpgradeTest.releasedSchemasAreUnchanged`.
3. With a private copy of a real database (never in git):
   `SCAN7_UPGRADE_DB=<dir> ./gradlew testDebugUnitTest --tests '*RealDbUpgradeTest*' --rerun -i`.
4. Real builds on an emulator: the **last released tag** in its own worktree and the new version, both
   `assembleRelease -Pscan7.idSuffix=.upg` (minified) with the same throwaway key (`-Pscan7.upload.*`,
   never the upload key). Install the old one, play a bit (players, a finished and a running game,
   settings), `adb install -r` the new one while the old one is on a round. Check Home, history,
   scoreboard, Stats, Rewind, the running game and the settings. `adb root` (Google APIs / ATD images) lets you
   put the fixture database into the old app, pull both databases and compare them. Also
   `bmgr backupnow` in the old app → uninstall → install the new one → `bmgr restore`.
5. After the Play rollout: update a phone that has the previous Play version, with real games on it.
   Only that tests Play's own signing and delivery.
