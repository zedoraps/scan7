<p align="center">
  <img src="docs/store/feature-graphic-en.png" alt="Scan7: scan your cards, keep score" width="720">
</p>

<p align="center">
  <a href="https://github.com/zedoraps/scan7/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/zedoraps/scan7?color=38D6F5&labelColor=15223A"></a>
  <img alt="Android 10+" src="https://img.shields.io/badge/Android-10%2B-38D6F5?labelColor=15223A">
  <a href="LICENSE"><img alt="License: AGPL-3.0" src="https://img.shields.io/badge/license-AGPL--3.0-38D6F5?labelColor=15223A"></a>
</p>

# Scan7

An Android score keeper for the card game Flip 7. Point the phone at a player's row of cards, press
the shutter, and Scan7 recognises the cards **on the phone** and adds up the points: number cards,
modifiers, x2 and the Flip 7 bonus. Check the result, fix a card if needed, and go on to the next
player.

- **Fast at the table.** Each player takes one scan, *Scan next* opens the next player's camera, a bust is one tap (with Undo), and you can also enter cards by hand.
- **The whole game.** Flip 7 and Flip 7: With a Vengeance (with its Brutal mode), saved players with avatars, seats as around the real table, running totals, the leader, a scoreboard, one more round on a tie, and a Solo challenge.
- **Stats and Rewind.** Wins, bust rates, records and a page per player, fun facts on Home, and a Rewind story of a game, a game night or all your games that you can share as a picture.
- **Several phones (beta).** Share a game with a QR code, and everyone scans their own players. The phones talk to each other directly over Bluetooth and Wi-Fi.
- **Private.** There is no account, no ads, no analytics and no internet permission. Photos never leave the phone ([privacy policy](docs/privacy.md)).

<p align="center">
  <img src="docs/readme/round_table.png" alt="Round, table view" width="24%">
  <img src="docs/readme/scoreboard.png" alt="Scoreboard" width="24%">
  <img src="docs/readme/gameover.png" alt="Game over" width="24%">
  <img src="docs/readme/newgame.png" alt="New game: pick players" width="24%">
</p>
<p align="center">
  <img src="docs/readme/stats.png" alt="Stats" width="24%">
  <img src="docs/readme/player_stats.png" alt="A player's stats" width="24%">
  <img src="docs/readme/story_night.png" alt="Rewind of a game night" width="24%">
  <img src="docs/readme/home.png" alt="Home with fun facts and past games" width="24%">
</p>

## Download
The signed APK is attached to each [GitHub release](https://github.com/zedoraps/scan7/releases/latest)
(Android 10 or newer). Google Play is coming. The Play and GitHub copies are signed differently, so
one can't update the other.

*Unofficial score keeper for Flip 7. Not affiliated with The Op Games.*

## Development
[docs/dev/DEVELOPMENT.md](docs/dev/DEVELOPMENT.md) covers building the app, training the detector and the project docs.
Coding agents start with [AGENTS.md](AGENTS.md).

## License
Scan7 is free software under the **GNU Affero General Public License v3.0** ([LICENSE](LICENSE))
because the app ships a detector trained with Ultralytics YOLO, which is AGPL-3.0. If you distribute a
modified version (or offer it over a network), you must publish its source under the same license.
The Play build links Google Play services (Nearby, for playing on several phones); an additional
permission under AGPL section 7 allows that ([LICENSE-EXCEPTION.txt](LICENSE-EXCEPTION.txt)).
`-Pscan7.foss=true` builds the app without Play services.

Third-party components:

| Component | Used for | License |
|---|---|---|
| [Ultralytics YOLO](https://github.com/ultralytics/ultralytics) (YOLO26n, pretrained weights) | training and the exported detector model | AGPL-3.0 |
| [LiteRT](https://github.com/google-ai-edge/LiteRT) (Google AI Edge) | on-device inference (GPU / CPU) | Apache-2.0 |
| Android Jetpack: Compose, Material 3, CameraX, Room, Lifecycle, Navigation 3, Core, Activity, SplashScreen | app UI, camera, database | Apache-2.0 |
| Kotlin, kotlinx.coroutines, kotlinx.serialization | language and libraries | Apache-2.0 |
| [ZXing](https://github.com/zxing/zxing) core | QR code for joining a shared game | Apache-2.0 |
| Google Play services Nearby (Play build only, not in `-Pscan7.foss=true`) | multiplayer: phone-to-phone connection | proprietary (Google APIs terms) |
| Unbounded, DM Mono fonts | app typography | SIL OFL 1.1 ([docs/third_party/](docs/third_party/)) |

The app shows these notices with their full texts under *About & licenses* (on Home, tap the version footer).
Flip 7 is a trademark of its owner and is only named to describe what the app is for; the app uses
none of the game's artwork, logo or fonts. The privacy policy is at [docs/privacy.md](docs/privacy.md).
