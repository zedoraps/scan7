# Store listing kit

This folder has drafts and specs for the Google Play listing (and an F-Droid / GitHub release). The
manual steps around them are in [../RELEASE.md](../dev/RELEASE.md).

| File | What |
|---|---|
| [listing-en.md](listing-en.md) | Name, short + full description, category (English, default language) |
| [listing-de.md](listing-de.md) | The same in German |
| [icon-512.png](icon-512.png) | Play icon, 512 × 512, 32-bit PNG (copy of `brand/play_store_icon_512.png`; full-bleed square, Play rounds the corners) |
| [feature-graphic-en.png](feature-graphic-en.png), [-de.png](feature-graphic-de.png) | Feature graphic 1024 × 500, 24-bit PNG, made by [make_feature_graphic.py](make_feature_graphic.py) |
| `screenshots/<locale>/` | Phone screenshots 1080 × 1920 (not in git, rerun `scripts/store-screenshots.sh`); `captioned/` holds the set with a caption band ([caption_screenshots.py](caption_screenshots.py)) |
| this file | Disclaimer, Data safety answers, content rating, screenshot shot list, feature graphic spec |

## Disclaimer (use it in the listing, the GitHub README and the F-Droid summary)
- EN: **Unofficial score keeper for Flip 7. Not affiliated with The Op Games.**
- DE: **Inoffizieller Punktezähler für Flip 7. Keine Verbindung zu The Op Games.**

"Flip 7" appears only as a descriptive reference (what the app is for), never as part of the app's
name or styled like the game's logo. No artwork, card images, fonts or logo of The Op Games in the
icon, screenshots or feature graphic. Screenshots of the camera show real cards on the table only as
small, incidental content of a scan (the app's purpose); prefer the table / list / scoreboard
screens, which show no card art at all.

## Data safety form (Play Console → App content → Data safety)
The answers rest on these facts. The release build has no internet permission, no SDKs that
collect data, no ads, no analytics and no crash reporter. Multiplayer (beta, Play build) sends the
shared game only directly between the phones at the table over Nearby Connections, never to the
developer or a server. Training-scan saving is compiled out of release behaviour (debug builds
only). Re-check these answers whenever a dependency or permission changes
(`app/app/build/outputs/logs/manifest-merger-release-report.txt`).

| Question | Answer |
|---|---|
| Does your app collect or share any of the required user data types? | **No** |
| Is all of the user data collected by your app encrypted in transit? | Not shown once "No" is answered (nothing is transmitted) |
| Do you provide a way for users to request that their data is deleted? | Not shown once "No" is answered; data lives only on the device (delete games and players in the app, or clear the app's data) |
| Result shown on the listing | "No data collected · No data shared with third parties" |

"No" is correct because Play counts data as *collected* only when it leaves the device.
The app processes camera frames on-device and never stores or sends them. Players, games and
settings stay in the app's private storage. Android's own Auto Backup (user-controlled, Google
account) is a system feature, not collection by the app. In multiplayer, player names, avatars and
scores go from phone to phone at the table (end-to-end between the users' own devices, encrypted by Nearby),
never to the developer or a third party, so it is neither *collected* nor *shared* in Play's sense.
The answer for location is **No** (neither collected nor shared). The location permission exists
only because Nearby discovery requires it, and Scan7 never reads or stores a location. Play services
itself may send its own diagnostics under the user's device settings. That is Google's system
service, not an SDK collecting for the app (re-check Google's current Data safety guidance for Nearby before
submitting).

Permissions to declare or explain (the full list is in RELEASE.md, *Permissions of the release build*):
- **Camera** (core feature: scanning the cards; asked at the first scan, with an explanation
  screen; after a permanent denial the screen links to the app settings). Also reads the QR code
  on *Join a game*.
- **Nearby devices: Bluetooth (advertise / connect / scan), Wi-Fi (`NEARBY_WIFI_DEVICES`, Wi-Fi
  state), local network (Android 17)**: multiplayer (beta) finds and connects the phones at the
  table with Google Nearby Connections. Asked only when the user taps *Share this game* or *Join a
  game*, with a one-line rationale.
- **Location (coarse + fine)**: required by Android / Nearby to discover nearby devices over
  Bluetooth and Wi-Fi, even on Android 17. Scan7 does not use it for location, never reads or
  stores a location, and does not ask for it in the background. Play may still ask for a location permission declaration in the Console; explain
  it as "needed only to find nearby phones for a shared game (Nearby Connections); the app never
  accesses your location". Asked only on Share / Join.
- **Foreground service `connectedDevice`** (+ notification): keeps the connection to the other
  phones alive while a game is shared or joined (screen off, camera open). Play asks for a
  foreground service declaration (type *connected device*, short description, possibly a video of
  the Share flow).
- The F-Droid / FOSS build (`-Pscan7.foss=true`) has only Camera, with no Nearby and no radio permissions.
  The WorkManager / Play AI delivery dependencies that LiteRT pulls in are excluded in both builds
  (see RELEASE.md, F-Droid).

## Content rating (Play Console → App content → Content ratings, IARC questionnaire)
- Category: **Utility, Productivity, Communication or Other** (it is a score keeper, not a game).
- Violence, sexuality, language, controlled substances, crude humour: **No**.
- Gambling or simulated gambling: **No** (Flip 7 has points, no stakes; the app has no betting,
  no currency).
- Users can interact or exchange content: **No** (no chat, no user-generated content). Multiplayer
  only syncs the score sheet between the phones at the same table, which people already share
  face to face. Re-check the wording of the current questionnaire.
- Shares the user's location: **No**. Digital purchases: **No**. Ads: **No**.
- Expected result: **Everyone / PEGI 3 / USK 0**.

Target audience (App content → Target audience and content): choose **13+** (13–15, 16–17, 18+).
Selecting ages under 13 puts the app under the Families policy (extra review, teacher-approved
rules). The game itself is for 8+, so the answer can change later. "Appeals to children": No.

Other App content answers: Ads **No**; App access **all functionality available without special
access** (no login); Government app **No**; Financial features **None**; Health **No**; News **No**.

## Screenshot shot list
Play takes 2–8 phone screenshots, PNG/JPEG, each side 320–3840 px, with **the long side at most
2× the short side**. 1080 × 2400 (2.22) is too long, so use **1080 × 1920** (9:16). Optional: 7" and 10"
tablet sets (1600 × 2560 profile). Same set per language (EN app language for the en-US listing,
German for de-DE).

Capture with the seeded demo data (fictional players, debug build on one emulator, never the
user's phone). The screenshots are **not in git** because the UI still changes. Rerun the script
before each listing update:

```sh
ANDROID_SERIAL=localhost:5561 scripts/store-screenshots.sh     # -> docs/store/screenshots/{en-US,de-DE}/<n>_<screen>.png
uv run --project ml python -I docs/store/caption_screenshots.py   # optional -> …/<locale>/captioned/ (caption band on top)
```

`store-screenshots.sh` builds and installs a `.store` debug build, sets 1080 × 1920 @ 420 dpi,
the per-app locale (`cmd locale set-app-locales`) and status bar demo mode (12:00, full battery,
no notifications), and takes the 8 shots below per locale (it retries blank or wrong captures).
Then it resets size, density, locale and demo mode and uninstalls `.store`. Options:
`--no-build`, `LOCALES='de-DE'`, `SHOTS='1:p6:round_table …'` (`<n>:<seed>:<open>`), `WAIT=…`.
Extra shots for the GitHub page or a later listing go to `<locale>/extra/` by hand (taken
2026-12-07: round list, round menu, game options, solo result, Rewind of a game and of all games).

| # | Screen (seed / open) | Caption EN | Caption DE |
|---|---|---|---|
| 1 | `p6` / `round_table`, table view mid-round | Score a whole round in a minute | Eine ganze Runde in einer Minute |
| 2 | `p6` / `scoreboard` | Every round on the scoreboard | Alle Runden in der Tabelle |
| 3 | `race8` / `gameover` | Who won tonight | Wer heute gewonnen hat |
| 4 | `stats` / `stats`, podium and totals | Who wins most, who busts most | Wer gewinnt, wer rausfliegt |
| 5 | `stats` / `player_stats` | Every player's own stats | Die Statistik jedes Spielers |
| 6 | `stats` / `story_night`, Rewind of a game night | A Rewind of your game night to share | Ein Rückblick auf euren Spieleabend zum Teilen |
| 7 | `stats` / `home`, fact banner + past games | Your past games and fun facts | Deine Spiele und lustige Fakten |
| 8 | `many` / `newgame`, player picker with search | Find your players fast, even in a long list | Mitspieler schnell finden |

The set was renewed for v0.3.0 (2026-12-07). A scan review shot (`p6` / `review`, caption "Scan the
cards, get the points") is left out: it needs a real table photo. If you add it, keep the cards
small and incidental. For German shots switch the
emulator (or the app's per-app language) to German first. The debug build's Home footer shows the
version line, which is fine. Check that no shot has private photo content, real names, or card
art bigger than the scan itself. Captions are optional overlays (design them in the brand colors
with DM Mono / Unbounded, never the game's fonts).

## Feature graphic (required, 1024 × 500)
The current files are [feature-graphic-en.png](feature-graphic-en.png) / [feature-graphic-de.png](feature-graphic-de.png)
(icon and wordmark, tagline "Scan your cards. Keep score." / "Karten scannen. Punkte zählen.", a
tilted phone scanning plain numbered cards in brand scan boxes). Regenerate after changing the
script:

```sh
uv run --project ml python -I docs/store/make_feature_graphic.py   # -> docs/store/feature-graphic-{en,de}.png
```

Spec:
- Size **1024 × 500 px**, JPEG or 24-bit PNG **without alpha**, ≤ 15 MB.
- Background: ground `#0A1220` with a soft surface `#15223A` panel, accent `#38D6F5`.
- Left: the Scan7 icon (from `brand/scan7_icon_1024.png`, ~300 px) and the wordmark "scan" +
  "7" (Unbounded Bold, "7" in accent). Below: the short claim in DM Mono, e.g. "Scan the cards.
  Get the score." / "Karten scannen. Punkte sehen."
- Right: a phone frame with screenshot 1 (table view), slightly tilted, or the cyan scan box
  (white outline) motif from the logo.
- Keep important content inside the central ~ 924 × 400 area (Play may crop it or overlay a play
  button on promo videos). No text smaller than ~ 24 px. No Flip 7 artwork, logo or card images.
  Don't write "Flip 7" large (if at all, only in the small disclaimer style).
- Make one per language if it carries text (EN, DE).
