# Scan7: multiple phones in one game (spec)

> Spec, 2026-10-19. Status: **merged into main as a beta feature** (Share this game / Join a game, both labelled BETA; DB v6). M1–M3 are built and JVM-tested. A first field test on 2 phones (Pixel 10 Pro with Android 17, Pixel 8 Pro with Android 16) is done and its fixes are in (§8, M4). Still open: the remaining proposals in §0.2, the design pass (§8), and a full game night with 3–4 phones and older API levels.
> Build: the flavorless default is the Play build with Nearby; `-Pscan7.foss=true` builds without Play services (no multiplayer, F-Droid). Field-test log: `adb logcat -s Scan7Nearby Scan7Frames` (every Nearby call and callback and every game message as JSON). Debug builds also keep those lines with timestamps in `files/logs/nearby_log.txt` (~2 MB + one old file; Debug menu → Connection log: view / share / clear, or `adb shell run-as <package> cat files/logs/nearby_log.txt`), see §6.3.2.
> Context: [APP_FLOW.md](APP_FLOW.md) (game flow), [../design/DESIGN_HANDOFF.md](../../design/DESIGN_HANDOFF.md) (look), [../AGENTS.md](../../AGENTS.md). App: `minSdk 29`, `targetSdk 37` (Android 17).

---

## 0. Decisions, proposals, open questions

### 0.1 Decided by the user
1. On the **host** (the phone that runs the game) the user taps **"Share this game"** (the user called it "connect others").
2. **1–10 more people scan the host's QR code** with Scan7 on their own phone. Every phone needs the app.
3. Each guest **picks who they are** (a player of this game).
4. Each guest **picks the players they will scan**. Those players are highlighted on that phone and get a small device badge on the other phones, in both the table and the list view. A guest can technically still record other players, but the main flow is to scan only your own.
5. Guests then scan their players.
6. Guests can **only edit their own recent entries** (the running round). They can't make general score changes.
7. Guests **can't change totals** (no Adjust total).
8. Guests **can't end a round** (no Close round, Next round or End game).
9. **Reuse the existing UI** as much as possible. The guest UI is the normal round screen with fewer buttons.
10. **"Same players, new game"** keeps the joined guests connected. They move to the new game automatically.
11. **Home** gets **"Join a game"**. The **round screen** gets **"Share this game"** (the QR).
12. **Guests keep a copy of the game in their history**, marked "joined" (read-only).
13. **Play services are OK.** The transport is **Google Nearby Connections (`P2P_STAR`)**. F-Droid isn't a target for multiplayer, so a Play flavor of the build is fine (§6.4).
14. **Players can be managed during a game** (planned on main). Only the host adds or removes players. Guests' claims on a removed player are dropped (§4.7).
15. **A guest never replaces a value that is already scanned**, not even for a player it claimed. Only the host can. A guest may change only what that phone entered itself, in the running round (rule 6).
16. **The host's "Scan next" skips players a guest has claimed.** It walks the unclaimed players plus the host's own.
17. **Phones are named only after people**, for example "Philip's phone" ("Philips Handy"), taken from the phone's "me" player. There are no device names.
18. **Guests can save a joined game's players to their own players list** (U17).
19. **A phone may join without a player of its own ("Just helping").** It must then enter a name, which names the phone ("Grandma's phone"). At most **11 phones** take part: the host and 10 guests, helpers included.
20. **Guests' training scans stay on the guest phone**, under that phone's own debug setting.
21. **Test hardware.** 2–3 real phones are available later. Until then, unit tests with fakes (FakeNetwork, a fake `ConnectionsApi`) cover everything.
22. **The host always plays in practice.** When its "My profile" player is in the game (and no other phone is them), the host is that player from the start (decided 2026-10-25, Q-4: `GameRepository.myPlayerId`, on sharing and on each new game), so guests see "Philip" and their history names the host; "You are" on the share sheet still changes it. Otherwise, until it picks a player, its label stays **"Host"**. There is no helper name for the host.
23. **"Save players" matches by name only** (trimmed, ignoring case). The avatar doesn't count.
24. **When multiplayer ships, the `play` flavor becomes the default build** (`installPlayDebug`, …). The **`foss` flavor without Play services stays buildable.** This is done: the flavorless default is the Play build, and `-Pscan7.foss=true` (or `-Pscan7.flavors=true` with the `foss` flavor) builds without Play services.
25. **A guest may bust any open player of the running round, also players it doesn't scan** (even ones another phone scans), decided 2026-10-19 and kept as built. The bust then counts as that phone's entry: only it (or the host) may undo or change it. Scores follow the same rule; the main flow stays "scan your own players" (rule 4).
26. **A guest may change the avatar of its own player ("me") and of the players it scans** (decided 2026-10-25), from the player sheet ("Change avatar": the avatar editor without the name). Nobody else's, and never a name. A helper without a player changes only its scans. The host stores the new avatar on its player for good (like an edit on the host) and sends everyone a snapshot; the guest's joined copy follows. Avatars are not part of the game state, so this is a `set_avatar` message, not a game action, and it isn't queued while offline. Players the host edits on its own phone while sharing reach the guests the same way.
27. **My profile** (decided 2026-10-25). Each phone has a profile: name + avatar + a random profile id (UUID, made on the first save, kept like the device id; `GameRepository.myProfile`, settings key `my_profile`). It is asked once before the first Join (prefilled from the player this phone said it was when it last shared a game, if any) and edited in Home ⋮ → **My profile**. It stays local until it is sent in `hello`.
28. **Join matching and aliases** (decided 2026-10-25). The host matches a joining phone's profile (`JoinMatch`): (a) a seated player aliased to that profile id, else (b) the only seated player with the same name (trimmed, ignoring case; stored as an alias), becomes the phone's `me` at once (no "Who are you?" step; scanned by it unless another phone scans them). A player who already is another phone (or the host) is never matched. (c) Otherwise "This phone" offers **Add me to the game** (the host seats the profile in the running round as a new open player, also in the host's Players list with the guest's avatar, reusing a stored player aliased to it or with its name; the host sees a short snackbar "Dora joined the game") or **I'm one of these** (pick a seated player: claimed and stored as an alias for next time). Add me seats a profile **once**: sent again (double tap, a resend after a reconnect), it claims the player it seated (decided 2026-10-25, MP-2). If a seated player with the profile's name (or aliased to it) already is another phone's `me`, Add me is refused with `ALREADY_PLAYING` ("Dora is already in the game on another phone."); that phone can still pick "I'm one of these" or Just helping (decided 2026-10-25, Q-1). Aliases live on the host (`player_aliases`, DB v10). If several players aliased to the profile are seated, the **newest** alias wins (a claim refreshes it), not the seat order; a guest who was matched (or had claimed) one player and then picks another with "I'm one of these" corrected a wrong match, so the alias to the first player is removed (decided 2026-12-06, review B2-1: before, a wrong alias came back every game). Games record who hosted them (`games.hostProfileId`, on both sides) and, on a joined copy, the profile this phone joined with (`games.guestProfileId`), for cross-game statistics later. Extra players to scan (`scans`) work as before.
29. **Version check on joining** (decided 2026-10-25, field test: Scan7 dev and the Play build never found each other, the guest only said "host not found"). The QR / join link carries the sharing app's id incl. build suffix (`a=`) and the protocol (`v=`); the Join screen checks them (`JoinCompat`) before any radio and says why it can't join: another app (Scan7 vs Scanjo, from the id or the scheme; the in-app scanner reads both schemes), another build of the same app ("store version" vs "test version", with both app ids), or another protocol (who must update). Codes without these fields (older ones) are tried as before.
30. **Several games in a row with the same phones** (decided 2026-10-25: "playing several games in a row must not need new QR scans"). See §2 "End of round / game over" and §4.6. A long break doesn't need a new QR either: the paused or saved share continues with Play again / New game for 12 h (§4.9 rule 9, 2026-11-24).
    - **Host Game over while sharing:** "N phones stay connected", **Play again** (primary: same players, same game and options, starts at once, `GameRepository.playAgain`), **New game** "Change first" (New game on the Game step with these players, `Route.NewGame.samePlayers`; Back leads to "Who's playing?" to untick someone who left), **Home** and **Stop sharing** (asks first). Either start moves every guest along (`hostMovedTo`), claims kept.
    - **Guest Game over:** the result, "Waiting for the next game on Philip's phone…" / "You switch over by yourself when it starts.", Save players, Home, Leave game.
    - **Host gone after the game** (it stopped sharing: the new `ended` message; removed this phone; or not reachable for 20 s, still retrying): "Philip's phone stopped sharing the game" / "Can't reach Philip's phone" + **New game with these players** (primary) and **Take over as host**, Home, Save players. Both open a sheet with the game's players ticked (untick who isn't playing; "players who aren't in your list yet are saved to it" is the consent), then New game on the Game step on this phone (`GameRepository.playersForOwnGame`: a player already in the list by name is reused, a hidden stand-in is saved); the phone leaves the old session. Take over as host then opens the new game's share sheet (QR, `Route.NewGame.shareOnStart`); the copy says the other phones scan it and don't move over by themselves.
    - **A guest whose player isn't in the next game** (or was removed mid-game) is asked **"Who are you now?"** ("Anna isn't playing in this game.") instead of staying a silent helper (`ClientView.formerMe`); its scans of players still seated stay. A phone with a profile is matched again first (`HostSession.newGame` runs `JoinMatch` for phones without a `me`).

### 0.2 Proposals (please confirm or change)
- **P1. One screen for steps 3 and 4**, "Who are you? · Who do you scan?". "Me" is preselected as scanned. You can add extra players, e.g. a neighbour without a phone. "Just helping" asks for a name instead. A player another device already scans shows that device's badge. Claiming them anyway asks first ("Take over Cleo from Anna's phone?"), and then they move to you. The same goes for "I am Anna" when another phone already is Anna (e.g. a new phone).
- **P2. "Share this game"** sits in the round menu (Actions group) and as a small icon in the round header (host only). It opens a **share sheet** with the QR, the connected devices (who they are, whom they scan, online or offline) and **Remove** per device (confirmation, destructive style). The sheet also has **Stop sharing**.
- **P3. Conflicts.** The host decides, and its DB is the single source of truth. If two devices score the same player, the later one gets **"Already scored by Ben's phone (+30)"** with only **OK** (decided: guests never replace; the host can fix it). The host can always replace any entry.
- **P4. Guest restrictions are hidden, not greyed out.** This covers Close round, Next round, End game, Adjust total, Rearrange seats, target and game settings. When everyone is done, the guest's bottom bar shows **"Waiting for <host> to close the round"** (text, not a button). Edit, Rescan and Reset to open show only on the guest's own entries of the running round. Other entries show "Scored by <device>".
- **P5. Host leaves or its phone dies.** Guests see a non-blocking banner, "Connection lost · reconnecting…". They can keep scanning, and their scans wait in an outbox and are sent on reconnect. When the host goes back into the game, the same session continues on its own (§4.9). **Host migration is out of scope for v1.**
- **P6. "Scan next"** on a guest walks only its own claimed players. (The host side is decided, see rule 16.)
- **P7. Badges.** The own players get a cyan outline plus a small "YOU SCAN" tag on the card or row. Other devices' players get a small phone badge with that device's owner avatar (initial). This needs a design pass (handoff rule).
- **P8. Leaving.** "Leave game" (guest round menu) releases that phone's claims. A plain disconnect keeps them, so the badge goes to "offline" and the claims come back on rejoin.
- **P9. Guest scoreboard.** It is read-only, including closed rounds (no reopen or edit).

### 0.3 Open questions
- **Automatic host hand-over** (rule 30, not built). "Take over as host" starts a new session on that phone; the other guests must scan its QR, because guests only talk to the host (P2P_STAR) and nobody else holds the new session's id and token. A real hand-over would need the old host, while still connected, to pass a successor's session (id + token) to every guest, e.g. "Hand over to Anna's phone" before leaving: Anna's phone creates the session, the host relays the link, every guest joins it by itself. Not possible once the host is already gone. Worth it?
- **Play again outside sharing.** Play again shows only while the game is shared (the plain Game over keeps "Same players · New game"). Offer it on every Game over?

---

## 1. User stories

| # | As … | I want … | Acceptance |
|---|---|---|---|
| U1 | host | to tap **Share this game** and show a QR | The QR and "0 phones connected" show within 1 s. Advertising runs while the sheet is closed (foreground-service notification), until Stop sharing or until it idles (§4.9) |
| U2 | guest | to tap **Join a game** on Home and scan the QR | Connected within 10 s with one permission prompt. Then "Who are you · Who do you scan?" |
| U3 | guest | to say who I am and whom I scan | My players are highlighted on my phone. The others see my badge on them within 1 s |
| U4 | guest | to scan my own row on my phone | After the review and OK, my result shows on every phone within 1 s. A pending result shows a hollow ✓ until the host confirms |
| U5 | everyone | to see the live table | Every phone shows the same results, totals, leader and round. Remote results flash briefly ("by Anna's phone") |
| U6 | host | to take over a player who has no phone | Unclaimed players are the host's by default. The host can scan or edit any player, any time |
| U7 | guest | to fix my own mistake | Edit, Rescan, Reset and Undo bust on my own entries of the running round |
| U8 | host | to close the round, end the game, adjust totals | As today. Guests see the result. Guests never get these buttons |
| U9 | guest | to leave and come back | After Leave, the history copy stays and the claims are released. Rejoining by QR sends a snapshot and offers the claims again |
| U10 | guest | my phone dropping off (screen off, out of range) to cost nothing | It reconnects by itself and gets a snapshot. Scans made meanwhile are sent then |
| U11 | late joiner | to join in round 5 | A snapshot of the whole game, then step U3 |
| U12 | host | my phone dying or the app being killed not to lose the game | The game is in the host's DB. Going back **into the game** (Home → Resume) continues sharing with the same QR, and guests reconnect; opening Scan7 alone shares and shows nothing (changed 2026-11-24, §4.9) |
| U13 | host | "Same players, new game" with everyone still connected | Guests switch to the new game, and their claims stay |
| U14 | host | to add or remove a player mid-game (once main has it) | Every phone updates. Claims and entries of a removed player go away |
| U15 | host | to remove a phone | It is disconnected and can't rejoin this session. Its claims are released |
| U16 | guest | a copy of the game in my history | A history row marked "Joined · Philip's phone" opens a read-only scoreboard |
| U17 | guest | to save the joined game's players to my own players list | "Save players…" lists the players I don't have yet (matched by name), all ticked. Save adds them with their avatars |
| U18 | helper without a player (e.g. Grandma keeps score for the kids) | to join and scan others | "Just helping" plus a name. My phone shows as "Grandma's phone", and I claim the players I scan |

---

## 2. UX per screen (minimal, reuse first)

Everything new uses existing components: `Scan7ConfirmDialog`, the M3 bottom sheet, `PlayerAvatar`, the round cards and rows, the camera chrome and the snackbar or toast. **New screens and badges need a design pass with the user before M3 is built** (DESIGN_HANDOFF rule).

**Home**
- **"Join a game"** goes under the pinned **Players · New game** row (since 2026-10-25 a full-width outlined button of the same height, with the BETA tag). It opens the join flow.
- The Resume card of a shared game shows "Shared · 3 phones". On a guest it shows "Joined · Philip's phone" while the session lives.
- In Past games, joined games show the tag **"Joined"**. Tapping one opens the read-only scoreboard, and they can be deleted like any other game.
- **Save players (U17).** "Save players to my list" sits on the joined game's scoreboard (header link), its Home long-press menu, the joined round menu and its Game over screen (2026-10-25: it was too hidden). A sheet lists the players this phone doesn't have yet (the existing player rows with avatars, all ticked), and **Save** adds them. If none are new, it says "All players are already in your list".

**Join flow (guest, new)**
1. **QR scanner.** It uses the existing camera chrome (back arrow, title "Scan the QR on the host's phone", no shutter). ZXing core (Apache-2.0, pure Java) decodes the CameraX frames. A `scan7://join?...` deep link also works from the system camera.
2. **Connection checklist** (§6.3.2) when something blocks the join: Bluetooth / Wi-Fi / Location / location permission / "Nearby devices" with on/off, why, and a button each (system dialog, settings, or app settings once Android stops asking). It goes on by itself when everything needed is on. The QR screen shows the same checklist under the camera.
3. "Connecting…", then **Who are you? · Who do you scan?** (P1). This reuses the New game player list (avatar rows). The top section, "I am", is a single choice plus **"Just helping"**, which shows a name field ("Your name", required, max 24 characters). The second section, "I scan", is multi-select with me preselected. Rows claimed by another phone show its badge. **Done** opens the round screen.
- **Naming everywhere.** A phone is "<me>'s phone" (DE "<me>s Handy"), a helper's phone is "<name>'s phone", and the host is its "My profile" player when that player plays (rule 22), else "Host" until it picks one. A phone that hasn't picked yet shows "Joining…". No device names are shown.

**Round screen: host**
- The header has a small **share icon** next to ⋮ (cyan while this phone really shares, with a small count of the connected phones). When opening the game continued a saved session, a note below the header says **"Sharing this game again"** with **Details** (the share sheet); a share too long ago is offered once: "This game was shared" with **Share again** (§4.9). The round menu has **Share this game** in its Actions group.
- **Share sheet.** It shows a big QR and the short code, then the devices (owner avatar, name, "scans: avatars…", ● online / ○ offline, and ✕ Remove, which asks "Remove Anna's phone?" in destructive style), then **Stop sharing** (with a confirmation). In **You are**, a player who already is another connected phone is greyed out and named by that phone ("Dora's phone"): the host can't pick a guest's person there (decided 2026-10-25, Q-2).
- Cards and rows of guest-claimed players carry the device badge. A remote result flashes "by Anna's phone" for 2 s.
- **Scan next** on the host skips guest-claimed players (rule 16). When only guest players are open, the bottom shows "Waiting for Anna's phone, Ben's phone" and **Close round**.
- Close round: if a guest still has an open player, the existing confirmation adds "Anna's phone is still scanning Ben." (one line per connected guest phone with open players it scans).

**Round screen: guest** (the same composables, fewer actions)
- Header: logo · Table|List · ⋮. The guest's ⋮ holds Scoreboard, **Who do you scan?** and **Leave game** (with a confirmation). Rearrange seats and End game are left out.
- Own players are highlighted (P7). Others' players have badges.
- The bottom shows **Scan next · <my next open player>** (P6). Close round is left out. When all my players are done, **Scan next** gives way to "Waiting for Philip to close the round" (muted text), or to "All your players are done" while others are still open.
- Player sheet: an open player has Scan · Enter manually · Bust. My own done entry has Edit · Rescan · Reset to open. Someone else's entry shows the result and "Scored by Ben's phone", read-only. Adjust total is left out.
- Banner states are "Connection lost · reconnecting…" (non-blocking); "Not connected · this is only a copy · Join again" after 20 s without a connection; and "Removed by the host" (blocking, returns to Home; the phone can rejoin by scanning the QR).

**Scan flow (both)**
- The camera, review and manual screens are unchanged. On a guest, OK sends the intent and returns as usual. The card shows a **hollow ✓ (pending)** until the host's event arrives.
- Refusals become a `Scan7ConfirmDialog`-style info dialog, such as "Already scored by Ben's phone (+30)" · OK, or "Round 3 was closed by Philip" · OK.
- Photos and training JPEGs never leave the phone.

**End of round / game over**
- The host is unchanged. On a guest, the end-of-round view replaces **Next round** with "Waiting for Philip…". Game over on a guest shows the result, **"Waiting for the next game on Philip's phone…"**, Save players, Home and **Leave game**, with no New game buttons. When the host taps **Play again** or starts a **New game** (with the same or other players), every guest goes straight to round 1 of the new game with its claims kept (U13); a guest whose player isn't in it gets "Who are you now?".
- **Host Game over while sharing** (rule 30): "3 phones stay connected" · **Play again** (primary) · **New game** (Change first) · Home · **Stop sharing** (asks first: "The other phones are told that you stopped. They keep their copy of this game.").
- **Host gone** (stopped sharing, removed this phone, or unreachable for 20 s): the guest's Game over says so and offers **New game with these players** and **Take over as host** (sheet: who plays on, saved to the list; take over = the new game opens with its QR; the others scan it, nobody moves over by themselves), Home, Save players. On a guest's round screen, a stopped host shows the banner "Philip's phone stopped sharing · this is only a copy" (no Join again).

---

## 3. Roles and permissions

| Action | Host | Guest |
|---|---|---|
| Score an open player (scan / manual / bust), running round | ✅ | ✅ (anyone; the main flow is own players) |
| Edit / rescan / reset / undo bust a done result, running round | ✅ any | ✅ **only entries this phone made** |
| Replace a value another phone or the host entered (even for a claimed player) | ✅ | ❌ ("Already scored by …", OK only) |
| Edit results of closed rounds, reopen a round | ✅ | ❌ |
| Close round · Next round · End game · Abandon | ✅ | ❌ |
| Adjust total / remove an adjustment | ✅ | ❌ |
| Rearrange seats, view per game, target | ✅ | ❌ (the Table/List view toggle is local only) |
| Claim players ("who do you scan") | ✅ (always wins) | ✅ (asks before taking players from another phone) |
| Add / remove players mid-game, rename players | ✅ | ❌ |
| Change a player's avatar | ✅ any (Players list) | ✅ **only "me" and the players this phone scans** (rule 26) |
| Share / stop sharing / remove a phone | ✅ | ❌ (Leave only) |

One pure function enforces this on both sides: `GuestRules.refusal(action, state, authors, device)`. The host checks every intent with it, and the guest UI uses the same function to decide which buttons to show. The authors (`trackAuthors`, same code on both sides) record the guest that entered each result of the running round; a host action that leaves a result as it was (closing and reopening the round) keeps its author, so after a reopen the guest edits its own entries again (MP-3). Avatars likewise: `GuestRules.mayChangeAvatar(device, playerId)` (guest UI) and `GuestRules.avatarRefusal(state, device, playerId)` (host).

---

## 4. Architecture

### 4.1 Host-authoritative event log and snapshot (built)
- The **host's Room DB is the source of truth.** Guests never write game state. They send **intents** (`Intent{intentId, baseSeq, action: GameAction}`).
- `GameAction` is a sealed, `@Serializable` wire form of the `GameState` mutations:
  - **player actions:** `ScoreCards` (Brutal mode: optional `bonusTarget`, the Flip 7's −15 for that player), `ScorePoints`, `Bust`, `UndoBust`, `ResetToOpen`, `SetBustMinus` (Brutal mode: minus cards on a bust);
  - **host-only:** `AdjustTotal`, `RemoveAdjustment`, `RestoreAdjustment`, `CloseRound`, `NextRound`, `CloseRoundAndStartNext`, `ReopenRound`, `EndGame`, `SetTarget`, `ReorderSeats`, `SwapSeats`, `MoveSeat`, `MovePosition`, `ChangeLineup`.
  
  Player actions carry an **explicit round**, so a late intent never lands in the next round.
- **One action path on every phone.** `GameRepository.apply(gameId) { state -> GameAction }` handles every game change the UI makes. Each existing method (`scoreCards`, `bust`, `closeRoundAndStartNext`, `changePlayers`, …) is now a one-liner on top of it, so the screens didn't change. Without a session, the action goes to `applyLocal`. That runs one transaction and returns the stored state, so new adjustments come back with their row ids. While the game is shared, a registered `ActionRouter` takes the action instead:
  - **Host:** `HostSession.perform`. The session's `store` is `applyLocal`, so the host's own taps and the guests' intents take the same path. The event then carries the ids the host's database assigned (`withAssignedIds`).
  - **Guest:** the action is mapped to host ids and sent as an intent (§4.5). The copy changes only when the event arrives. The caller gets an optimistic state, so "Scan next" can move on.
- The host numbers every applied action with a gap-free **`seq`** and broadcasts `Event{seq, at, action, intentId, by}`. **Guests mirror** it by running the same `GameAction.apply(state, at, seq)`. A seq gap or an apply failure makes the guest send a `ResyncRequest`, and the host answers with a `Snapshot`. Every join and rejoin gets a `Welcome` with the full snapshot, which is about 7 KB gzipped for 10 players and 30 rounds.
- `GameState.scanOnly` (not stored, filled in by the repository) restricts "Scan next" per phone. A guest walks its own players, and the host walks everyone no guest scans.

### 4.2 Conflict handling (in order, per intent)
1. A **duplicate** `intentId` (a retry after a reconnect) gets the original outcome (`IntentAck` or the same refusal). It is never applied twice.
2. A **host-only** action gets `NOT_ALLOWED`.
3. **Stale.** If the result the intent targets changed after the guest's `baseSeq` (another phone scored that player, or the round was closed), the intent gets `STALE` with `author` ("Already scored by Ben's phone"). Only changes by **another** device count (the host, another phone, or unknown after a restart): the phone's own changes in between never make its next intent stale, so a quick correction or two offline scans of the same player go through (the host keeps who last changed each result, `TouchedResult.by`; MP-1). `baseSeq` is the seq the guest saw when the user **started** the action (opened the camera), not when it was sent.
4. The **guest rules** (§3) refuse an older round or another device's entry with `NOT_ALLOWED` and `author`.
5. If **`GameState` refuses** it (game over, unknown player, nothing to undo), the intent gets `INVALID`.

There are no merges and no CRDT. The order of arrival at the host decides, and the app shows every refusal to the user (P3).

### 4.3 Claims ("who do you scan")
- The host keeps a **roster**: `DeviceInfo{deviceId, me, helperName, scans, connected}`, with the host itself as `"host"`. It broadcasts `Roster` on every change (join, drop, claim, leave, remove). The UI names a phone with `DeviceInfo.label(players)` (`OfPlayer(name)`, `Helper(name)`, `Host` or `Joining`). `ShareText.phone()` turns that into the localized name: "Philip's phone", "Philips Handy", and "Klaus’ Handy" after s, ß, x or z.
- `Claim{me, scans, helperName, force}`:
  - `me = null` means "just helping" and needs a `helperName` (`ClaimProblem.HELPER_NAME_MISSING`); an unknown `me` is `UNKNOWN_PLAYER`.
  - Players another device scans, or a `me` another phone already is, get `ClaimRejected{conflicts}`, and nothing changes. The UI asks, then resends with `force = true`, which moves the players (and the `me`). It asks up front from the roster it knows; a claim refused for conflicts anyway (two phones tapped Done at about the same time) reopens the claim screen with the other phone's mark.
  - The host's own claims always win for `scans`. The host picks its "me" on the share sheet, which doesn't offer a player who already is a guest's `me`; `HostSession.claim` refuses such a `me` anyway (returns `false`, nothing changes), so no guest is left a nameless phone (decided 2026-10-25, Q-2).
- **Scan next.** `ScanOrder.next(state, roster, device)` decides it (rule 16), and the app applies it through `GameState.scanOnly`.
- Claims are **UI guidance only**, not permissions. Any guest may score an open player (rule 4). Badges, highlights and Scan next come from the roster.
- Claims survive a disconnect (shown offline) and a rejoin (same `deviceId`). "Leave game" (`leave` message) releases them (P8).
- The limit is 10 guest phones (`MAX_GUEST_DEVICES`) plus the host, 11 in all. Helpers count too. The 11th guest gets `SESSION_FULL`, while a known phone rejoining is always let in.

### 4.4 Identity
- **My profile** (rule 27): `PlayerProfile{id, name, avatar}`, sent in `hello.profile` (guest) and `welcome.hostProfile` (host). The host keeps the guests' profiles in memory per device (every hello sends it again) and its aliases in `player_aliases(profileId, playerId)` through `HostDirectory` (`ShareRuntime`: the repository; tests: `InMemoryDirectory`). Matching runs in `onHello` only for a phone without a claim (no helper name, no `me`); `claim{me}` with a profile stores (or refreshes) an alias and removes the alias to the phone's previous `me` if that was someone else; `claim{addMe}` seats the profile (`ChangeLineup`, dry run first: `CANNOT_ADD` leaves nothing stored) and claims it.
- **`deviceId`** is a random UUID per install (`GameRepository.deviceId()`, settings table). It recognises a returning phone on a new transport endpoint, and the old link is dropped. It is never shown; phones are named after people (rule 17).
- **Player ids** in the protocol are the **host's** Room ids, valid inside the session. The snapshot and `ChangeLineup` carry `PlayerDto{id, name, avatar}`. A guest keeps a map from host ids to local ids (`mapPlayerIds` on states and actions).
- **Shared game id:** `sessionId:hostGameId` (`games.gameUid` on the guest's copy). A rejoin updates the same copy; "Same players, new game" makes a new copy.
- **Adjustment ids.** The host's database assigns them, and the event carries that id (`AdjustTotal.id`, `RestoreAdjustment.id`), so "remove adjustment" addresses the same adjustment on every phone. The guest's copy keeps its own row ids and matches adjustments by content. No extra column was needed.

### 4.5 Offline-first and persistence (built: DB v6; profiles DB v10)
- **DB v10** (AutoMigration 9 to 10, `MigrationTest.v9ToV10_…`): table `player_aliases(profileId, playerId → players ON DELETE CASCADE, createdAt)`, `games.hostProfileId`, `games.guestProfileId` (rule 28). Tests: `ProfileMatchTest` (matching, add me, wire), `ProfileRepositoryTest`, `JoinCompatTest`, TPS `profileWithAMatchingName_…`, `addMe_…`.
- **DB v6** (AutoMigration 5 to 6, schema `app/schemas/…/6.json`, `MigrationTest.v5ToV6_…` in androidTest) adds:
  - `games.joinedFrom` (the host's name; `null` means this phone's game) and `games.gameUid`;
  - `players.joinedOnly` (hidden guest stand-ins);
  - the table `share_sessions(gameId, role HOST|GUEST, sessionId, token, stateJson, updatedAt)`.
  
  Joined games are excluded from "the game to resume", from "abandon other unfinished games", from previous-seating lookups and from the Players list. They are included in the history, even while unfinished ("Joined · Philip").
- **Host.** The game state is stored as today. `HostSessionState` (seq, roster with claims, entry authors, the last 1024 intent outcomes, the seq that last changed each result, and `floorSeq`) is saved in `share_sessions` after **every** game or roster change (joins and claims too). Sharing the same game again (e.g. after an app restart) **resumes the same session**. The QR stays the same, nothing is applied twice, the claims are kept, and only intents for results changed after their `baseSeq` are stale.
- **Guest.** `ShareRuntime` writes the `ClientSession` mirror into a **read-only joined copy** (`saveJoinedGame`), using hidden local players (`joinedPlayers`). `applyLocal` refuses joined games. Only the session's router changes them, and the view mode stays per phone. `share_sessions` holds the outbox, the intent counter, a random per-session nonce and the id map (`GuestSaved`), so a scan made offline survives an app restart. Intent ids are `device:nonce:n`, so a phone that left or was removed and joins again never reuses an old id. The restored copy is routed to the session at once, and its actions go to the outbox even before the first snapshot arrives. "Save players to my list" turns hidden players into normal ones (`keepJoinedPlayers`, matched by name).

### 4.6 Lifecycles
- **Late join / reconnect.** The guest sends `Hello{lastSeq}`, the host answers `Welcome{seq, snapshot, roster}`, and the guest resends its outbox (same ids).
- **Guest drop.** The host marks it offline and keeps its claims. The Nearby client transport rediscovers the same session with backoff (1 s … 30 s) and says hello again.
- **Host app killed / phone dies.** Guests show the banner (P5) and keep queueing, and their phones keep a full copy. When the host shares again, the session resumes from `share_sessions` and guests reconnect. It continues by itself when the user is **back in that game**, never on app start (U12, §4.9, user 2026-11-24; from 2026-10-25 until then every app start shared the newest saved host session again, however old). If the host phone is gone for good, the guests keep their read-only history copy. Host migration is not in v1.
- **Same players, new game / Play again.** `ShareRuntime.hostMovedTo(newGameId)` calls `HostSession.newGame`. The seq continues, staleness and authors reset, and claims are kept for players still in the game. A phone left without a `me` is matched by its profile again; otherwise its `ClientView.formerMe` names the player it was and the claim screen asks "Who are you now?". Each guest gets a new joined copy and is moved to its round screen: at once from any screen that shows the old game (round, menu, scoreboard, Game over, Rewind), and from a scan or manual entry of the old game when it is left (`Stack.guestMove`; the move stays pending until then, also when the screens are recreated). After a restart on Game over, the host shares again with its saved code and a guest rejoins (as on the round screen), so the next game still comes along.
- **Stop sharing / remove a phone.** Removed phones get `HelloRejected(REMOVED)` and are disconnected. Their saved session is deleted (no knocking after a restart), and scanning the QR again lets them back in. Stop sharing (`stopHostingNow` without `keepSession`: the share sheet, Game over, the notification, deleting the game, sharing another game) first calls `HostSession.end()`: every linked guest gets `ended` and a graceful disconnect, frames after it are ignored, and over the radio the runtime waits 500 ms before `HostTransport.stop` (stopAllEndpoints would drop the frame). From the moment sharing ends, this phone's own taps go straight to its database (the route is removed before the flush). The guest goes to `ClientStatus.ENDED` and first writes the host's last state to its copy (also when the last event and `ended` arrive together; the same for a removed phone): no reconnects, saved rejoin deleted, radio service off, no notification. A **pause** (joining another game, Try again) only calls `stop()`: the guests see a drop and keep trying. Then the radio stops (no advertising) and the session row goes, so the next share is a new QR. The row is deleted **first**, before `end()` publishes that this phone no longer shares: the auto-resumes (round screen, Game over, app start) look for that row, and during the 500 ms flush they used to share the same code again (MP-5). A stopped share never resumes by itself.

### 4.7 Managing players during a game (built on main's `withLineup`)
- Adding or removing players goes through main's Players flow (`changePlayers` / `addPlayerToGame` / `removePlayerFromGame`), which is now the host-only `ChangeLineup` action on `GameState.withLineup`. The event carries the new players' names and avatars. A player who already played stays in the scoreboard as `DepartedPlayer`.
- Every phone drops a **removed** player's claims (`me` or `scans`) and their entry authors. Intents still in flight for them are `STALE`, or `INVALID` once the guest saw the change ("Cleo is no longer in this game").
- An **added** player appears unclaimed, so the host scans them by default and any guest can claim them.

### 4.8 Threading
Sessions are plain Kotlin and not thread-safe. `ShareRuntime` runs all of them on one session thread (`scan7-share`). The radio transports' timers run on it, and every Nearby callback (Nearby calls them on the main thread) is posted to it in order by `SerialConnectionsApi`. Until 2026-10-19 the callbacks ran the transports and sessions on the main thread while sends, timers and joins ran on the session thread; the repository routers switch to it, and the UI observes `ShareRuntime.state` plus the usual Room flows. The host's store calls Room with `runBlocking` on that thread. Room works on its own executors, so this can't deadlock.

### 4.9 When the radio and the notification run (decided 2026-11-24)
User report: *the notification is always there, even without pressing Share*. Cause: every app start shared the newest saved host session again (until Stop sharing, without any age limit). The rules now, all decided in one plain-Kotlin class (`share/SharePolicy`, JVM-tested; `ShareRuntime.publish` asks it after every change, when the app comes on screen or leaves it, and at its next deadline):

1. **App start runs nothing**: no radio, no service, no notification on Home or any other screen outside a game, for hosts and guests.
2. **Back in the game continues its saved session** (`ShareRuntime.continueSaved`, called by the round screen, the round menu, the scan camera, a running game's scoreboard and Game over): the host shares with the same code and claims, the guest rejoins. That is also the case when Android killed the app and restores one of these screens, or after an idle pause in the same process; a screen outside the game (Home, a past game's scoreboard) doesn't, and the host's abandoned game never does. A paused joined game doesn't block it: it is set aside, its saved rejoin (claims, outbox) stays. **Recency limit: 12 h** since the session was really in use (`share_sessions.updatedAt` = when a phone was last connected, or the user last tapped Share / joined; opening the game alone doesn't refresh it). The host's **finished** game continues by itself for 10 minutes after its end or the last connected phone (rule 9 has the rest); a guest waits for the next game on its finished one, so there it is 12 h too. Opening a game never deletes a saved session. After the limit the game just opens, and the host is told **once** per share: "This game was shared · **Share again**" (opens the share sheet). Share this game / scanning the code again (**Join again**) always continue the same session. A continued share shows the cyan share icon and the note "Sharing this game again · **Details**" (opens the share sheet, where Stop sharing asks first). Both notes sit right below the header, away from Scan next and from the other notes.
3. **Actively sharing** (Share this game, Play again / New game while sharing, or rule 2): foreground service + notification, also with the screen off or the app in the background.
4. **Idle sharing pauses itself**, only while the app is in the background: nobody connected for **30 min** (from the last phone or from leaving the app, whichever is later), or at once when the radio stopped (rule 6) or Android refused the service. A pause stops the radio and the notification and keeps the session; guests see a drop (never `ended`) and reconnect later. **With a phone connected it never pauses**, also not after the game.
5. **Guest**: connected = service + notification. Host lost (or not found yet): searching goes on in the background for **10 min**, then pauses without a notification (`ClientSession.detach`: no `leave`, the claims stay); in the app it searches as long as it takes. Back in the joined game (or on the Join screen) it searches at once. While paused the session, its router and its **outbox** stay, so scans are kept and sent later, also after process death. Leave, a host that ended sharing, a removal or refusal stop everything at once. After a refusal for another protocol (`VERSION_MISMATCH`) the saved session (claims, outbox) stays like a paused one: once both phones are updated, scanning the same code again (or opening the game after an app start) continues it in the same copy.
6. **The notification is never untrue**: service and notification exist only while something advertises, searches or is connected. A radio that can't work (permission, setting, too many failures) shows none, and the header's share icon is not cyan; in the background host and guest are then paused, so being back in the game tries afresh. The icon shows the number of connected phones as a small count, so "shared" and "somebody is connected" differ by more than color. Texts: "Sharing your game" · No phones connected yet / No phones connected right now / n phones connected; "Joining a game", "Joined the game on …", "Reconnecting to …".
7. **Android**: the service is only started while the app is on screen (12+). If Android refuses it anyway (or its type's permission is missing, 14+: `CHANGE_WIFI_STATE`, install-time), sharing runs in the app and pauses in the background. The service stops **itself** when there is nothing to show (`stopService` before it was in the foreground crashes the app). The deadlines use a coroutine (exact while the phone is awake; it stands still in deep sleep) plus an alarm: `setAndAllowWhileIdle` to the non-exported `ShareIdleReceiver`, no exact-alarm permission. It is inexact: usually within minutes, Android only promises within an hour; in Doze (a phone lying on the table) it still fires, but at Android's next opportunity (about every 9–15 min, rarer in battery saver). So a pause in a sleeping phone comes late rather than never. A Solo challenge started while sharing ends the share of the game it abandons (New game takes the phones along). Starting a join is single flight like sharing; leaving or sharing overtakes a join that is still starting.
8. **One notification category** in Android's settings: "Shared games" / "Geteilte Spiele" (id `shared_games`, kept for good), "Shown while this phone shares a game or is connected to one", created on every app start (the name follows the app's language), low importance, no badge; on a locked screen that hides sensitive content the guest's notification names nobody. The former category `multiplayer` is deleted and its importance or off choice carried over. Android shows the notification up to 10 s later (`FOREGROUND_SERVICE_DEFERRED`), so a short share doesn't flash one. Nothing depends on it being shown: blocked or with POST_NOTIFICATIONS denied, sharing works and is stopped in the app. No settings entry in the app: long-pressing the notification opens its category. FOSS builds have none.
9. **Long breaks between games** (45 minutes of dinner, both phones in the pocket): a finished game's paused or saved share isn't forgotten. The host's Game over keeps **Play again / New game** ("Sharing is paused · the next game continues it") for 12 h; the tap counts as sharing: `hostMovedTo(next, from)` continues the old session (same code) and moves it to the next game. Guests search again when they are back on their Game over and follow, with their claims and without a new QR. Stop sharing there forgets the code. After 12 h Game over is the plain one.

The Home Resume card doesn't say that its game was shared (kept uncluttered; the round says it at once).

---

## 5. Protocol

### 5.1 Framing
The transport sends one BYTES payload per message: `[format byte][body]`. Format `0` is UTF-8 JSON and `1` is gzipped JSON (used from 4 KB). The body is `{"v": <protocol>, "m": {"type": "...", ...}}`, encoded with kotlinx.serialization (already a dependency: polymorphic sealed classes, `classDiscriminator = "type"`, `ignoreUnknownKeys`). The design limit is **32 KB per frame**. Nearby's own limit is about 1 MB, and a measured 10-player, 30-round snapshot is about 7 KB gzipped.

### 5.2 Messages
```
guest → host                                  host → guest
hello{sessionId, token, deviceId, lastSeq?,    welcome{sessionId, seq, snapshot, roster, hostProfile?}
      profile?}
                                   [frozen]   hello_rejected{reason, hostProtocol}   [frozen]
intent{intentId, baseSeq, action}             event{seq, at, action, intentId?, by?}
claim{me?, scans[], helperName?, force, addMe} intent_ack{intentId, seq}         (duplicate)
resync{lastSeq}                               intent_rejected{intentId, reason, detail?, author?}
leave{}                                       snapshot{seq, snapshot}
                                              ended{}   (stop sharing, for good)
set_avatar{playerId, avatar}                  roster{devices[]}
                                              claim_rejected{conflicts[{playerId, deviceId, isMe}], problem?}
                                              avatar_rejected{playerId, problem}
snapshot = {game: GameDto, players: [PlayerDto], authors: [{round, playerId, deviceId}]}
```
`reason`: join `VERSION_MISMATCH | BAD_TOKEN | WRONG_SESSION | SESSION_FULL | REMOVED`, intent `STALE | NOT_ALLOWED | INVALID`; claim `problem`: `HELPER_NAME_MISSING | UNKNOWN_PLAYER | NO_PROFILE | CANNOT_ADD | ALREADY_PLAYING` (the last three: "Add me to the game"; `ALREADY_PLAYING` names the player in `claim_rejected.name`); avatar `problem`: `NOT_ALLOWED | UNKNOWN_PLAYER` (also when the host couldn't store it). An accepted `set_avatar` is answered by a `snapshot` to everyone (same seq).

### 5.3 Wire DTOs
The domain classes (`GameState`, `PlayerResult`, …) are **not** annotated. The protocol has its own DTOs (`GameDto`, `RoundDto`, `ResultDto`, `WireCard{label, ignored}`). Card labels are the stable detector labels (`ml/config/cards.yaml`), so refactoring the domain can't silently change the wire format.

### 5.4 Versioning
- `PROTOCOL_VERSION = 2` (decided 2026-11-24). Peers need the **same version**; otherwise the join is refused and the phone says who must update. 1 = v0.1.0 to v0.2.0 (the closed test), 2 = everything after them: v0.2.0 phones would play Brutal mode and one more round on a tie differently. Adding an optional field with a default needs no bump, because old peers ignore unknown keys, **unless they would play or show the game differently**. Anything else bumps the version. A missing field must mean what the older version played: no `onTie` = `SHARED_WIN`.
- The codec reads `v` **before** decoding the message and refuses non-frozen messages of another version (`UnsupportedVersion`).
- **Frozen forever:** the frame layout, `hello`, `hello_rejected`, and the `JoinRejection` values. An outdated phone can therefore always be told "Update Scan7 on this phone", and `hello_rejected.hostProtocol` lower than its own tells an updated phone "Update Scan7 on the host's phone" (`ShareText.joinRejection`).
- The QR carries `v` and the app id `a` as well, so the joiner says at once that it can't join (`JoinCompat`, rule 29).

**Design note: playing together across app versions** (not built; different versions are refused, see above). `hello` and `welcome` carry `protocol` (the newest version the phone speaks) and `minProtocol` (the oldest it still speaks); both phones use the highest version in both ranges, and the session encodes every frame with it. New wire fields are additive with defaults (old peers ignore them, `ignoreUnknownKeys`), so most changes need no bump; a bump comes only with a change an older peer can't read, and the newer side keeps the older encoder until `minProtocol` moves past it. With no common version, `hello_rejected{VERSION_MISMATCH, hostProtocol, hostMinProtocol}` (frozen) tells the guest which phone is too old ("Update Scan7 on this phone" / "on the host's phone"); the QR's `v` does the same before connecting. Build ids (`a`) stay a hard check: different app ids never find each other over Nearby.

---

## 6. Transport: Nearby Connections

### 6.1 Shape
- The strategy is **`P2P_STAR`**: the host advertises, and guests discover. The service id is `<applicationId>.mp` (`nearbyServiceId`; debug suffixes give separate ids, so a debug build and a release build never mix). Only BYTES payloads are used.
- **Names on the Nearby layer** (`JoinAuth`). The host advertises `s7|<sessionId>` (short, because it goes into BLE advertisements). The guest ignores every other name, so it skips other Scan7 games nearby. It requests the connection as `j1|<nonce>|<HMAC-SHA256(token, "scan7-join|sessionId|nonce")>`. The host **rejects requests without a valid proof** before any game data flows, and accepts the rest automatically (no "compare the codes" dialog). The token never goes over the air in clear, and `hello` checks it again.
- **Owned interface.** `ConnectionsApi` (`multiplayer/nearby/`) is the slice of `ConnectionsClient` we use (advertise, discover, request, accept/reject, send BYTES, disconnect, lifecycle callbacks). `GmsConnectionsApi` (`src/play/`) forwards it 1:1 and maps status codes to `ApiError`. All logic lives in plain Kotlin:
  - `NearbyHostTransport` / `NearbyClientTransport` implement `HostTransport` / `ClientTransport`.
  - `FrameChunker` splits frames above the BYTES limit (9-byte header: magic, message id, index, count) and drops lost, foreign or oversized frames. The session then resyncs.
  - The client transport **keeps its link**. After a drop it reports `onDisconnected`, rediscovers with backoff (1, 2, 4, 8, 16, 30 s; a connection attempt times out after 30 s) and reports `onConnected` again, so `ClientSession` sends a fresh `hello`. An `onEndpointLost` before the handshake also retries. A connection the host rejected is not retried.
  - The `missingPermissions` and `blockingSetting` checks run before Nearby is touched. Every Nearby failure keeps its status code (`ApiResult.Failed.code`), and `NearbyCodes` maps it to permission / setting / radio (see §6.3.1). Nothing retries by itself behind a permission or setting message.
  - Graceful disconnects wait 300 ms, so `hello_rejected` or `leave` frames still get out.
  - Callbacks are expected on one thread: the session thread (`SerialConnectionsApi` posts Nearby's main-thread callbacks there).
  - **Every connection attempt of the guest has its own callbacks** and only the current one may end the link. On the guest side the host keeps one endpoint id for all links, so a late `onDisconnected` (or a late failed send) of an earlier link names the current link's id too. Field test 2026-10-19: taken for the loss of the current link, it made the guest link again on every scan (the host closed the previous link after each rejoin, and that disconnect arrived about 30 s later as the next "drop"). A send that fails "not connected" also closes the guest's side of the link before rediscovering, so no half-open link lingers. The guest never discovers while it is linked or mid-handshake.
  - The host keeps **one link per phone**: a hello from a new endpoint replaces the phone's older link (closed, its later frames and its disconnect ignored), so the phone stays connected with its claims.
- A **foreground service** runs while hosting or joined (`foregroundServiceType="connectedDevice"`), so screen-off and the camera don't kill the link. Its notification follows the session: host "Sharing your game · 2 phones connected" with a **Stop sharing** button, guest "Joined the game on Philip's phone" with **Leave game** (`ShareText.notice`; when it runs, and its category: §4.9). The buttons act without the in-app confirmation (a notification can't ask; both are easy to undo); a guest round screen whose session ended that way goes back to Home. "Keep screen on" already applies on the round and camera screens.
- Disconnects: Nearby's `onDisconnected` becomes the transport's `onPeerDisconnected`. The guest reconnects with exponential backoff (1, 2, 4 … 30 s). The host sends `hello_rejected` and waits about 300 ms before `disconnectFromEndpoint`, so the frame is not lost.

### 6.2 QR content
`scan7://join?v=2&a=<applicationId>&s=<sessionId>&t=<token, 128-bit base64url>` (`JoinLink`; `v` and `a` may be missing in older codes: unknown, still tried; a session is `s` + `t`, `JoinLink.sameSession`), shown with ZXing core. The short code on the share sheet is the first 6 characters of the session id. It is a fallback for a broken camera and goes with a "Nearby games" list. Joining by short code asks the host "Let Anna's phone join?" because the token is missing.

### 6.3 Permissions (requested only on Share or Join, with a one-line rationale)
| API level | Runtime permissions Nearby needs | Manifest |
|---|---|---|
| all | `ACCESS_COARSE_LOCATION` and `ACCESS_FINE_LOCATION` (field test: Play services Nearby refuses discovery without both even on Android 17, status 8034 / 8036; discovery also needs the Location *setting* on, on every API level, §6.3.1) | `ACCESS_WIFI_STATE`, `CHANGE_WIFI_STATE` on **all** API levels (Nearby checks them, 8032); location without `maxSdkVersion` |
| 29–30 (Android 10–11) | location only | `BLUETOOTH`, `BLUETOOTH_ADMIN` (`maxSdkVersion=30`) |
| 31–32 (Android 12 / 12L) | plus `BLUETOOTH_SCAN`, `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT` | none |
| 33+ (Android 13+) | plus `NEARBY_WIFI_DEVICES` | none |
| 37 (Android 17, our target) | plus `ACCESS_LOCAL_NETWORK` for the Wi-Fi LAN medium (declared) | none |
| all (M3) | `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE` (34+), `POST_NOTIFICATIONS` (33+, optional) | none |

This is implemented as `NearbyPermissions.required(sdk)` / `missing(sdk, isGranted)` / `rationale(sdk)` and unit-tested per API level. The `play` manifest (`src/play/AndroidManifest.xml`) follows the Nearby get-started guide.

On 12+ the radio permissions show as **one "Nearby devices" dialog**, followed by the location dialog (precise). Location needs a clear rationale on every API level ("Android needs location access to find nearby phones. Scan7 never stores or shares your location"). The exact list is checked against the current [Nearby get-started guide](https://developers.google.com/nearby/connections/android/get-started) when M2 starts.

#### 6.3.1 Failures, settings and diagnostics (field report 2026-10-19)
Samsung phones couldn't join a game hosted on the Pixel 10 Pro (Android 17), but the Pixel could join theirs. The Join screen on the Samsungs flickered between "Connecting" and the permissions message although the permissions were granted. The cause was a resume effect keyed on the radio status: Nearby reported `MISSING_PERMISSION_*`, our check found everything granted, and the effect ran leave + join in a loop (each time deleting the saved session and restarting the service). The Pixel's logcat from that evening had already rotated, so Nearby's actual code is unknown. **Likely cause: Location switched off on the Samsungs.** Android turns BLE scanning off together with Location unless BLUETOOTH_SCAN declares `neverForLocation` ([AOSP BLE](https://source.android.com/docs/core/connect/bluetooth/ble)). Scan7 doesn't declare it, because Nearby needs location. Only discovery scans, which fits the asymmetry. Nearby lists 8025 `MISSING_SETTING_LOCATION_MUST_BE_ON` as deprecated, so it may report this case under another code.

- **Settings first.** `Radio.settings()` reads Location (`LocationManagerCompat.isLocationEnabled`), Bluetooth and Wi-Fi. `NearbyPermissions.blockingSetting()` blocks **discovery when Location is off (every API level)**; the message says Android needs Location on to find nearby phones and that Scan7 never stores or shares the location. The result is `TransportStatus.NeedsSetting(LOCATION)`, and Nearby's 8025 maps to the same state. Bluetooth off and Wi-Fi off are only recommended items of the connection checklist (§6.3.2; the try goes on: Nearby can still use the other radio); a Nearby code that names Bluetooth as a setting still gives `NeedsSetting(BLUETOOTH)`.
- **Nearby's code decides** (`NearbyCodes`: 8025 setting; 8029–8039 permissions, each with the permission it names; 8007 / 8012 / 8013 radio; 8001–8003 already active; 8008 / 8009 / 8050 busy). If Nearby names a permission and our check finds one missing, the state is `MissingPermissions(list, code)` (Allow). If our check finds everything granted, the state is **`NearbyRefused(permission, code)`**, with App settings + Try again and no automatic retry.
- **Bounded retries.** A radio error, an unanswered request or a host lost mid-handshake backs off (1…30 s), and after **6 failures in a row** the transport stops at `Failed(error, code)` with Try again. A successful link resets the count; a drop of an established link still reconnects without limit. **8008** (`STATUS_ALREADY_HAVE_ACTIVE_STRATEGY`) clears Nearby once (stop advertising / discovery, `stopAllEndpoints`) and tries again after 500 ms. A second 8008 fails. The host retries `startAdvertising` the same way.
- **"Not found yet"**: after 20 s of discovery without the host, the state is `NotFound` ("Keep the share screen open on the host's phone and hold the phones close together"). Discovery keeps running.
- **Retry once per return from the settings.** Every settings button (`RadioPermissionRequest.openSettings`: app, Location, Bluetooth, Wi-Fi panel, Play services) sets a flag. `OnReturnFromSettings` (ON_RESUME) tries once: the guest with `ShareRuntime.retryJoin()` (a fresh radio link, saved session and outbox kept) and the host with `retryHosting()` (paused and shared again with the same QR code).
- **Play services** missing or too old (`GoogleApiAvailability`) overrides the transport state and offers Play's own update flow.
- **Technical details** (collapsed, also in release builds) on the Join screen until joined and on the share sheet. They show the role and state, tries / requests / failures in a row, the last code + name + call, "Nearby says missing: X", every required and install-time permission ✓/✗, Location / Bluetooth / Wi-Fi, Android version, maker and model, the Play services version and availability, the app version, and the last 30 events of `RadioLog` (in memory, 200 events). `RadioLog` is fed by GmsConnectionsApi, Radio, the transports and FrameLog. FrameLog adds **message types only** (no JSON, no names). "Copy log" puts the text on the clipboard (a toast below API 33). Nothing is written to disk or uploaded.

#### 6.3.2 Connection checklist and connection log (user report 2026-10-25: "state which settings should be enabled … and link to the settings")
- **Checklist** (`share/ConnectionChecklist.kt`, plain Kotlin + `ConnectionChecklistTest`; Android reads in `ui/share/RadioPermissions.kt`, rows in `ConnectionChecklistUi.kt`). Items: Bluetooth, Wi-Fi, Location (setting), location permission (precise, every API level), "Nearby devices" permission (31+). Each row: ✓ / ⚠, On / Off / Allowed / Not allowed, a plain "why" (Bluetooth finds the phones, then Wi-Fi for speed; Wi-Fi needs no network; Location: Android requires it, Scan7 never reads or stores it) and a button: Bluetooth = the system "turn on" dialog (`ACTION_REQUEST_ENABLE`; needs `BLUETOOTH_CONNECT` on 31+, else Bluetooth settings), Wi-Fi = `Settings.Panel.ACTION_WIFI`, Location = location settings, permissions = the system dialog, or the app settings when Android won't ask again (denied, no rationale).
- **Blocking**: both permission groups; the Location setting for the guest only (the host only advertises: there it is "Recommended"); Bluetooth and Wi-Fi are recommended, both off blocks. `RadioPermissionRequest.run(role)` replaces the old one-line rationale: nothing blocking → starts at once; else the checklist dialog ("Before the phones can connect", Cancel backs out) that continues by itself when the last blocking item is fixed.
- **Live**: re-read on ON_RESUME, on the system broadcasts (Bluetooth state, Wi-Fi state, Location mode / providers) and after the permission and Bluetooth results. On the Join screen and the share sheet the checklist sits on top of the radio panel: expanded when something is missing, one line "Ready to connect" (+ Show checklist) when all is on. When a missing item gets fixed, the panel starts one fresh try (debounced 800 ms).
- **"Trouble connecting?"** under the radio line on Failed / Reconnecting / NearbyRefused / NotFound, or for the guest after 20 s without a link: keep the phones close, screens on, keep the host's share screen open (guest), same Scan7 version, check the list on both phones, Try again / share again.
- **Connection log (debug builds only)**: `share/ConnectionLog.kt` writes every `Scan7Nearby` / `Scan7Frames` logcat line (full frame JSON, so with player names) with a timestamp to `files/logs/nearby_log.txt` via `RotatingFileLog` (cap 2 MB, then `nearby_log.1.txt`; one old file). Started by `Radio` (play) on first use; release builds never install it. Debug menu → **Connection log** shows the last 400 lines, Share (both files as one text through the debug-only FileProvider `${applicationId}.connectionlog`, `src/debug/AndroidManifest.xml`), Clear. Or `adb shell run-as net.moesli.scan7 cat files/logs/nearby_log.txt`.

Unit tests: NTT `nearbyNamingAGrantedPermission_stopsWithoutRetrying`, `locationOff_isNeedsSetting_…`, `radioErrors_stopAfterSixInARow_…`, `alreadyHaveActiveStrategy_…`, `hostNotFound_after20s_…`, `host_retriesRadioErrors_…`; NPT `nearbyCodes_…`, `settings_…`; `share/RadioTextTest`, `share/ConnectionChecklistTest`, `share/RotatingFileLogTest`.

### 6.4 Dependency, flavors, license
- `com.google.android.gms:play-services-nearby` is **proprietary** (Play services) and needs Play services on the phone, which excludes de-Googled ROMs and Huawei.
- **Builds.** The flavorless default is the **Play build** (`com.google.android.gms:play-services-nearby:19.5.1`, `GmsConnectionsApi` and the permission manifest from `src/play/`), with the usual task names (`assembleDebug`, `installDebug`, `testDebugUnitTest`, `lintDebug`). `-Pscan7.foss=true` compiles `src/foss/` instead: no Play services, Share and Join hidden. `-Pscan7.flavors=true` instead adds the dimension `distribution` with `play` (default) and `foss`; the tasks then carry the flavor (`assemblePlayDebug`, `testFossDebugUnitTest`, …). Everything except `GmsConnectionsApi` is plain Kotlin in `main`, so all the tests run in every build. F-Droid (optional, docs/dev/RELEASE.md) builds `foss`. The user decided multiplayer isn't an F-Droid target.
- **AGPL.** Linking a proprietary library into an AGPL app is fine for the copyright holder. To let others redistribute the `play` build, add an **AGPL §7 additional permission** for Google Play services to the license notice (a standard pattern). The About screen lists Play services Nearby in the third-party notices (`ThirdPartyNotices`).
- Privacy note: the Play services SDK may send usage diagnostics (users can turn this off in system settings). Say so in the privacy policy.

### 6.5 Not chosen (short)
- **Local Wi-Fi with NSD and sockets (Ktor/WebSocket)** needs everyone on the same Wi-Fi (guest Wi-Fi with client isolation breaks it), or a local-only hotspot dance. Its main advantage would be F-Droid or iOS or browser viewers, and none of those is a goal. It stays possible later behind the same `HostTransport` interface.
- **Wi-Fi Direct / Wi-Fi Aware / raw BLE GATT / Bluetooth RFCOMM** are lower-level, unreliable on some OEMs or missing on many phones. Nearby already uses them internally.
- **Online (Firebase, Supabase, relay)** needs internet and a backend, against "fully local".
- Research links: [Nearby overview](https://developers.google.com/nearby/connections/overview), [strategies](https://developers.google.com/nearby/connections/strategies), [payloads](https://developers.google.com/nearby/connections/android/exchange-data), [Android 17 local network permission](https://developer.android.com/privacy-and-security/local-network-permission).

---

## 7. Security and privacy
- **Local only.** There is no account, no server and no internet. Nearby encrypts the link.
- **Join token.** It has 128 random bits per share session and appears only in the QR. `hello` compares it in constant time; a wrong token gets `BAD_TOKEN` and a disconnect. Stop sharing invalidates it. Removing a phone disconnects it without a ban, so it can rejoin by scanning the QR again.
- **Data exchanged:** player **names and avatar ids**, seats, results (status, points, **card labels**), adjustments (delta and note), helper names, a random per-install device id, and timestamps. Device models and device names are never sent. **No photos, no training JPEGs, no other games, no player stats.** Guests store the joined game (and those players) only as their read-only history copy, unless they save the players to their own list (U17).
- **Input from guests is untrusted.** Frames are size-limited (32 KB), and malformed or unknown messages are dropped. `GameState` and `GuestRules` validate every intent. A guest can't name another guest's `deviceId`, because the host fills `by` from the link.

---

## 8. Milestones

| | Scope | Status | Test plan |
|---|---|---|---|
| **M1 Protocol and session layer** | `GameAction`, DTOs and codec, `HostSession` / `ClientSession`, `GuestRules`, `ScanOrder`, claims, roster and labels, leave / remove / the 11-phone limit, new game, lineup changes, export / restore, `PlayerImport`, `FakeNetwork` | **Done** | JVM: `MultiplayerSessionTest`, `WireCodecTest`, `HostStoreTest` |
| **M2 Nearby transport (no device)** | Owned `ConnectionsApi`, Nearby host / client transports, `FrameChunker`, `JoinLink` / `JoinAuth`, `NearbyPermissions`, opt-in `foss` / `play` flavors | **Done** (`GmsConnectionsApi` not run on hardware yet) | JVM: `NearbyTransportTest`, `NearbyPartsTest` |
| **M3 Wiring and UX** | **Wiring:** merge of main (DB v5, strings, round menu); `GameRepository.apply` and `ActionRouter`; new actions; DB v6 and migration; `ShareRuntime` (session thread, host store, guest joined copy, saved sessions, `hostMovedTo`); `RadioSupport` (foss: none, also the default build; play: Nearby and the `ShareService` foreground service `connectedDevice`, notification, `scan7://join` deep link, permissions manifest); permission rationale and request; ZXing QR encode and the CameraX / ZXing QR reader. **UI** (existing components): Home "Join a game"; header share icon, menu row and share sheet (QR, code, "You are", phones with claims, online / offline, remove, stop sharing); "Who are you · Who do you scan" sheet (with the "Just helping" name, asks before taking over); guest round screen (host actions hidden, own players highlighted, other phones' badges, Scan next over own players, waiting line, connection banner, refusal dialog, sheet "Scored by …" read-only, no Adjust total); guests follow the host to game over and into the next game; joined history rows, read-only scoreboard and "Save players to my list"; EN and DE strings; Debug "Multiplayer (experimental)" in-process demo | **Built, JVM-tested, merged into main as beta**; build default flipped (Play default, `-Pscan7.foss=true`). Still open: the **design pass** (below); screenshot-matrix scenarios; a Compose test for the Join screen (camera); a TalkBack pass; a joined copy opened with no session and no radio still shows Scan buttons that fail silently (hide them) | JVM (Robolectric 4.16): `RepositoryActionPathTest` (Room), `ShareRuntimeTest` (host and in-process guest through the real repository calls: claims, badges, Scan next, refusals, round close, adjustments, removed player, Same players new game, leave), `RoundShareTest`, `RoundScreenShareUiTest`, `ClaimSheetUiTest` and `ShareSheetUiTest` (Compose on the JVM), `ShareTextTest`; androidTest: `MigrationTest.v5ToV6` (needs an emulator) |
| **M4 Field test with 2–4 phones** | A real game night with 1 host and 1–3 guests, mixed OEMs if possible. The first run of `GmsConnectionsApi` and `ShareService` on hardware | **2-phone test done** (Pixel 10 Pro with Android 17 as host and guest, Pixel 8 Pro with Android 16). Fixes from it: Wi-Fi state permissions on all API levels, coarse and fine location on all API levels, `ACCESS_LOCAL_NETWORK` declared; connect timeout 30 s; rejoin routing; the host resumes sharing automatically (same QR) after a restart. Open: 3–4 phones, other OEMs, API 29–31 | See "Still to verify on devices" below |

**Design pass (handoff rule, before shipping):**
- the share sheet layout and QR framing;
- the badge style (`ShareBadge`: cyan phone = mine, phone + initial = another phone; corner and size);
- the guest waiting line and connection banner;
- the claim sheet (radio and checkbox lists);
- the "Joined · Philip" history detail;
- the share icon in the header next to ⋮;
- the Home "Join a game" text button;
- the refusal dialog. It currently reuses `Scan7ConfirmDialog`, so it shows Cancel and OK; a single-button info dialog would be cleaner.

**Behaviour confirmed in the field test:** the host shares a QR; guests join, pick who they are and whom they scan; a host restart resumes sharing with the same code; guests rejoin automatically; a guest that can't reconnect within 20 s shows "Not connected · this is only a copy · Join again"; removing a phone disconnects it without a ban (it can rejoin by scanning).

**Still to verify on devices (Nearby doesn't run between emulators):**
1. Debug build on one phone: open Debug, then Multiplayer, host the running game, join as a virtual guest and open both round screens. Then check claims, badges, guest limits, the waiting line, the refusal dialog, Same players new game, leave and the joined history row. No radio needed.
2. `migration`: `./gradlew connectedDebugAndroidTest --tests '*MigrationTest*'` on an emulator (v5 to v6).
3. Play build (default `installDebug`) on 3–4 phones (2 done):
   - share, then the permission rationale, then the system dialog; the notification appears (up to 10 s later);
   - QR join from Scan7's Join screen **and** from the system camera (deep link);
   - parallel scans, screen off for 5 min, airplane-mode toggle, host app killed and then shared again (same QR);
   - remove a phone; an 11th phone gets "game full".
4. API 29/30 (location rationale and location setting), 31, 33 (16 and 17 done; `ACCESS_LOCAL_NETWORK` is declared).
5. `ShareService` stays alive with the screen off and the camera open; battery use per hour.

---

## 9. Where the code lives

- **`multiplayer/`** (plain Kotlin): protocol and sessions (M1), id mapping (`IdMapping.kt`), session state (`SessionState.kt`).
- **`multiplayer/nearby/`** (plain Kotlin): the Nearby adapter (M2).
- **`share/`**: `ShareRuntime` (sessions on the phone), `RadioSupport`, `ShareText`.
  - `src/play/…/share/Radio.kt`, `ShareService.kt`, `multiplayer/nearby/GmsConnectionsApi.kt` and `AndroidManifest.xml`: Nearby, compiled into the flavorless default build.
  - `src/foss/…/share/Radio.kt`: no radio (`-Pscan7.foss=true` or the `foss` flavor).
- **`ui/share/`**: share sheet, claim sheet, refusal dialog, Join screen (QR reader), permission request, save-players dialog.
- **`ui/round/RoundShare.kt`**: the round-screen mapping, banner and waiting line. Small hooks went into the round screen, header, menu, player sheet, cards / rows (`ShareMark` / `ShareBadge`), Home, history, scoreboard, game over and navigation (`Route.Join`, `DebugScreen.MULTIPLAYER`).
- **`data/`**: action path and routers, DB v6, joined copies, share sessions, device id.
- **`debug/MultiplayerDemoScreen.kt`**: the in-process demo.
- **`src/mptest/`** (play debug builds only): the TCP test radio and the harness's remote control; **`src/mptestTest/`**: the two-device scenarios and the TCP JVM tests (§11).

**Builds checked (before the default flip; re-check `-Pscan7.foss=true` too):**
- the flavorless `assembleDebug testDebugUnitTest lintDebug`;
- with `-Pscan7.flavors=true`: `assembleDebug` (foss and play), `testFossDebugUnitTest`, `testPlayDebugUnitTest`, `lintFossDebug`, `lintPlayDebug`.

Only the Play build contains Nearby, the service and the deep link.

---

## 10. Edge cases and robustness

Test abbreviations: **MST** is `multiplayer/MultiplayerSessionTest` (sessions on `FakeNetwork`), **NTT** is `multiplayer/nearby/NearbyTransportTest` (Nearby adapters on `FakeNearbyMedium`), **NPT** is `NearbyPartsTest`, **WCT** is `WireCodecTest`, **SRT** is `share/ShareRuntimeTest` (one phone, host and in-process guest), and **TPS** is `share/TwoPhoneShareTest`. TPS runs two phones as two databases and two `ShareRuntime`s over the fake Nearby radio. A restart there means the old runtime and its radio vanish, a new `GameRepository` and runtime start on the same database, and then the round screen's rejoin / resume call runs. "Manual" rows go on the two-phone checklist. Status: ✅ covered, 🛠 fixed in this pass (the test fails without the fix), ⚠ known gap or open question.

### Process death and restart
| Case | Expected | Covered by | Status |
|---|---|---|---|
| Guest restarts mid-round, host reachable | The round screen rejoins the saved session (same copy, claims, outbox); busts and scans reach the host | TPS `guestRestart_itsScansReachTheHostAgain` (field bug 1) | ✅ |
| Guest restarts while the host is gone | Scans go to the outbox even before the first snapshot and are sent when the host is back | TPS `guestRestart_whileTheHostIsGone_…` | 🛠 (every action failed "Not allowed" until a snapshot arrived) |
| Guest restarts with a scan pending | The outbox survives (same intent ids, applied once) | MST `guestRestart_keepsItsOutbox` | ✅ |
| Guest restarts before claiming | After the rejoin, "This phone" opens again once connected | Manual (UI) | ✅ |
| App restored straight onto the camera (guest or host) | The scan screen resumes the saved session silently (permissions granted), so the confirmed scan isn't lost on the read-only copy or missed by the guests | `ResumeSavedSession` in `ScanRoute`; manual (needs process death on a device) | 🛠 manual |
| Host restarts before any score (guests joined and claimed) | Same QR; joins and claims kept | TPS `hostRestart_beforeAnyScore_keepsTheGuestsClaims` | 🛠 (state was saved only after applied actions) |
| Host restarts mid-round and opens the game | Same session, guests reconnect by themselves, nothing applied twice | MST `hostRestart_resumesTheSameSession`, NTT `hostAppRestarts_…`, TPS `guestRestart_whileTheHostIsGone_…` | ✅ (field bug 2) |
| Host restarts while a guest intent is pending (guest was behind) | An intent for a result nobody touched is applied; one for a result changed after its base is STALE | MST `hostRestart_offlineScanOfAnUntouchedPlayer_isStillAccepted` | 🛠 (every older intent was stale after a restart) |
| Host edits while not sharing (restarted into another screen) | Guests get the current state on rejoin (Welcome snapshot) | none | ⚠ those edits aren't in the staleness log; a guest's own older entry for that player could still be replaced by its pending retry (narrow) |
| Permission revoked mid-session | Android kills the app, which works like a restart; the host resumes only with permissions (the share sheet's Allow), and the guest asks on the round screen | Manual | manual |

### When radio and notification run (§4.9)
SPT is `share/SharePolicyTest`, SNT `share/ShareNotificationTest` (src/mptestTest, play builds), SLD `SharingLifecycleDeviceTest`.

| Case | Expected | Covered by | Status |
|---|---|---|---|
| App start with a saved host or guest session | Nothing runs; opening the game continues it, same code and claims | TPS `hostAppStart_…`, `guestAppStart_…`, SRT `appStart_…`, SLD `appStart_…`, `guestProcessDeath_…` | 🛠 (every app start shared again) |
| Session last used more than 12 h ago | The game opens alone; Share / scanning the code continue it with claims and outbox; opening it alone doesn't refresh the limit | SPT, SRT `bugReport_…`, `openingTheGameAlone…`, TPS `longAgo_…` | 🛠 |
| Finished game, reopened | Host: by itself within 10 min of its end or the last phone, later (12 h) with Play again / New game; guest: 12 h; nothing is deleted | SPT, SRT `gameOver_…` | ✅ |
| 45 min dinner between two games, both phones paused (or killed) | Play again continues with the same code, the guest follows with its claims | TPS `dinnerBetweenGames_…`, SLD `longBreakBetweenGames_…` | 🛠 (a new QR scan) |
| After 12 h, running game | Told once "This game was shared · Share again" | SRT `afterTheLimit_…`, `RoundScreenShareUiTest` | 🛠 |
| Process death on the round / Game over / camera | Android restores the screen: continues | SLD `processDeathOnTheRound_…` | ✅ |
| Host alone in the background 30 min | Paused, no notification, session kept; back in the round: same code | SPT, SRT `hostAloneInTheBackground_…`, TPS `hostPauses…`, SLD `hostAlone…` | 🛠 (ran until Stop sharing) |
| Host in the background with a phone connected | Keeps sharing | SPT, TPS `hostInTheBackground_…`, SLD `bothInTheBackground_…` | ✅ |
| Finished game with a phone connected | Never pauses | TPS `finishedGame_…` | ✅ |
| Host's radio stopped, app in the background | Paused; back in the game: a fresh try | SPT, SRT `hostWithAStoppedRadio_…` | 🛠 |
| Paused joined game, own game opened or shared | Not blocked; the joined session and its outbox stay for later | SRT `aPausedJoin_…`, TPS `pausedGuest_hostsItsOwnGame_…` | 🛠 |
| Several joins at once, Back while one starts | One radio link; the starting one gives up | SRT `joining_isSingleFlight_…` | 🛠 |
| Phone asleep on the table | The alarm asks the policy again (Doze: late, not never) | SNT `idleAlarm_…`; real timing manual | 🛠 |
| Guest's host gone | 10 min of searching in the background, then paused; outbox kept, sent when the game is opened (also after process death) | SPT, TPS `guestWithoutItsHost_…`, `pausedGuest_…`, SLD `guestWithoutItsHost_…` | 🛠 (searched and showed its notification for ever) |
| Join screen left open / cancelled | Pauses after 10 min in the background / stops at once | SRT `joinLeftSearching_…`, `cancelJoin_…`, SLD `joinScreenCancelled_…` | 🛠 |
| Refused join, code no longer valid, radio stopped (permission, setting, 6 failures) | No notification | SPT, ShareTextTest, SRT `aRadioThatCantWork_…` | 🛠 ("Joining a game" / "Sharing your game" stayed) |
| Solo challenge started while sharing | The abandoned game's share ends | SRT `soloChallengeWhileSharing_…` | 🛠 |
| Android refuses the service | Works in the app, pauses in the background | SRT `androidRefusesTheService_…` | 🛠 (crashed) |
| Session gone before the service started | Foreground for no time, then gone | SNT | 🛠 (`stopService` before `startForeground` crashes) |
| Category off, POST_NOTIFICATIONS denied | Sharing works, stopped in the app; the choice survives updates | SNT, SLD `withoutNotifications_…` | ✅ |

### Drops and reconnects
| Case | Expected | Covered by | Status |
|---|---|---|---|
| Short drop | Offline badge on the host, claims kept; on reconnect a snapshot arrives and the outbox is resent | MST `reconnectAfterADrop_…`, NTT `droppedLink_reconnectsWithBackoff_…` | ✅ |
| Long drop (host gone) | Backoff 1…30 s; banner; after 20 s "only a copy · Join again" | NTT backoff tests; 20 s warning manual | ✅ / manual |
| Drop during the handshake (no result) | The request times out after 30 s, and the host is found again | NTT `unansweredRequest_timesOut_…`, `endpointLostWhileConnecting_…` | ✅ (field bug 3) |
| Drop during a snapshot / half-received chunked frame | The half frame is forgotten; the reconnect's Welcome carries a full snapshot | NTT `hostAcceptsOnlyTokenHolders_andForgetsHalfFramesOnDrop`, NPT `chunker_dropsLostOrForeignChunks` | ✅ |
| Lost event (seq gap) | A resync fetches a snapshot | MST `lostEvent_triggersAResync` | ✅ |
| Duplicate / replayed / future event | The same or an older seq is ignored, and a gap triggers a resync | MST `duplicateAndReplayedEvents_…` | ✅ |
| Retried intent (same id) | Applied once; the original outcome is sent back | MST `retriedIntent_isAppliedOnce` | ✅ |
| Same refusal twice (outbox resent on two reconnects) | Explained once | `ClientSession` guard (no fake can reorder it) | 🛠 |
| Rejoin from a new endpoint | The old link is dropped, same device; a late frame (even a hello) on the old link is ignored | MST `rejoinFromANewEndpoint_…`, NTT `hostKeepsOneLinkPerPhone_…` | 🛠 (a late hello on the old link took the phone's current link away) |
| Late disconnect / failed send of an earlier link (same host id on the guest) | Ignored: the current link stays, no new link | NTT `aLateDisconnectOfAnEarlierLink_…`, `aLateSendFailureOfAnEarlierLink_…`, TPS `scansInARow_keepTheOneRadioLink` | 🛠 (field test 2026-10-19: a new link on every scan) |
| Nearby callbacks vs. the session thread | Every callback runs on the session thread, in order | NTT `serialApi_runsEveryCallbackOnThePostedQueue_inOrder` | 🛠 (they ran on the main thread, racing sends, timers and joins) |
| Send fails "not connected" | Counts as a drop; the guest closes its side of the link first | NTT `sendFailing_notConnected_countsAsADrop`, `ownSendFailure_closesTheLinkBeforeLinkingAgain` | 🛠 |

### Conflicts and stale intents
| Case | Expected | Covered by | Status |
|---|---|---|---|
| Two phones score the same player | The first confirmed score wins; the other phone gets "Already scored by …" | MST `staleIntent_isRejected_firstConfirmedScoreWins`, SRT `aRefusedScan_…` | ✅ |
| Guest scores / busts a player the host already scored (race: its copy already showed it) | Sent anyway; the host refuses it and the guest shows the dialog "Already scored by Host" (was a silent failure on the phone) | SRT `hostAndGuest_playARound…`, MST `guestNeverReplacesAnotherDevicesValue_…` | 🛠 |
| Host closes the round while a guest's camera is open | The scan keeps the round it started in, so it is refused with the dialog "The round was closed in the meantime", and nothing lands in the next round | TPS `aScanForARoundTheHostClosed_…`, MST `scanForAClosedRound_…`, `aRefusal_remembersWhatWasRefused` | 🛠 (the scan screen used the copy's *current* round, so it landed in the next round) |
| Guest busts a player it doesn't scan (also one another phone scans) | Allowed (rule 25); it becomes that phone's entry, so only it or the host may undo it | MST `guestMayBustPlayersItDoesNotScan_…`, TPS `scansInARow_…` | ✅ (decided 2026-10-19) |
| Undo across phones | Only the phone that busted (or the host) may undo; an Undo after the host changed it is STALE | MST `undoAcrossPhones_…`, `guestEditsOnlyItsOwnRecentEntries` | ✅ |
| Host-only action from a guest | NOT_ALLOWED; never offered in the UI | MST `hostOnlyActionFromAClient_…`, `guestCannotEndARoundOrChangeTotals` | ✅ |
| Invalid action (unknown player, game over) | INVALID, nothing changes | MST `invalidIntent_…`, HostStoreTest `aRefusingStore_changesNothing` | ✅ |
| `baseSeq` = seq when the action was *sent*, not when the camera opened (§4.2.3); kept like this (decided 2026-10-19) | A result changed while the camera was open is already done in the copy, so GuestRules refuse it (same dialog) | none | ⚠ only differs if the event hadn't reached the guest yet |

### Claims and devices
| Case | Expected | Covered by | Status |
|---|---|---|---|
| Two guests claim the same "me" / scans | The second is asked, then takes over with force | MST `claimConflict_…`, `samePersonOnTwoPhones_…` | ✅ |
| Host claims a guest's player | The host always wins for scans; a guest's `me` is refused (Q-2) | MST `claimConflict_…` (host part), `scanNext_…`, `MultiplayerReleaseTest.hostTakingAGuestsMe_isRefused_…` | ✅ |
| Guest leaves and rejoins | Claims released; the rejoin is a new session whose intents aren't mistaken for old retries | MST `leave_releasesTheClaims`, `leaveAndJoinAgain_newIntentsAreNotSwallowedAsRetries` | 🛠 (its first new scans were acked as old ones and dropped) |
| Removed, then rejoins by scanning | Removed banner; the saved rejoin is deleted and the radio service is off; scanning the code joins again into the same copy | MST `removedDevice_…`, TPS `removedPhone_forgetsItsSavedRejoin_…` | 🛠 (the removal handler cancelled itself: the saved session stayed and the UI kept showing "joined") |
| Helper ("just helping") | Needs a name; counts as a phone | MST `phonesAreNamedAfterPeople_…` | ✅ |
| Session full (11th phone) | SESSION_FULL; a known phone still gets back in | MST `elevenPhones_…` | ✅ |
| Wrong token / other session nearby | Refused before any game data; other Scan7 games ignored | MST `wrongToken_…`, NTT `wrongToken_…`, `otherSessionsOnTheSameService_…` | ✅ |
| Version mismatch | `hello_rejected` (frozen) arrives before the disconnect, the phone says who must update, no search and no notification stay, the saved session and its outbox stay | MST `protocolVersionMismatch_…`, NTT `versionMismatch_…`, WCT, `ProtocolMismatchTest`, `JoinCompatTest` | ✅ |

### Game lifecycle
| Case | Expected | Covered by | Status |
|---|---|---|---|
| Player added / removed / left mid-game | The event carries names; claims and entries of leavers are dropped; late intents are STALE or INVALID | MST `playerRemovedMidGame_…`, SRT `samePlayersNewGame_andRemovingAPlayer_…` | ✅ |
| Seats rearranged by the host | Guests follow; a guest can't arrange | MST `seatsRearrangedByTheHost_…` | ✅ |
| Same players, new game (guests connected) | Guests move to a new copy, claims kept | MST `samePlayersNewGame_keepsGuestsConnected`, SRT | ✅ |
| Game over and new game while a guest is offline | On reconnect it gets the new game; its old outbox scan is STALE, not put into the new game | MST `gameOverAndNewGame_whileAGuestIsOffline_…` | ✅ |
| Guest restarts after a new game | It rejoins the new copy; the old copy's saved session is deleted | TPS `samePlayersNewGame_thenAGuestRestart_…` | 🛠 (old row kept, could be rejoined with an old outbox) |
| Host stops sharing | The radio stops, every phone is disconnected, and nobody gets back in with the old code | TPS `stopSharing_…`, MST `stoppedSession_letsNobodyIn` | 🛠 (advertising kept running and the stopped session let the guest back in and applied its scan) |
| Host deletes the shared game / guest deletes the joined copy | Sharing stops, or the guest leaves first; the deleted copy stays deleted | TPS `deletingTheGames_…` | 🛠 (the live mirror wrote a deleted copy back; the host kept sharing a deleted game) |
| Host ends the game | Guests follow to Game over | SRT; UI manual | ✅ |
| Play again (same lineup) while sharing | New game with the same seats, game and options; guests move along with their claims, no claim screen | SRT `playAgain_startsTheSameGame_…`, MST `playAgain_sameLineup_…`, `GameOverNextUiTest` | ✅ |
| Next game without a guest's player | That guest is asked "Who are you now?"; its other scans stay; a profile match claims at once | MST `newGameWithoutAGuestsPlayer_…`, `newGame_matchesAnUnclaimedPhoneByItsProfileAgain`, SRT `newGameWithoutTheGuestsPlayer_…`, `ClaimScreenUiTest` | ✅ |
| Host stops sharing after the game | Guests get `ended` (also over the radio), stop searching, forget the rejoin; Game over offers New game with these players / Take over as host | MST `hostEndsTheSession_…`, TPS `stopSharing_…`, SRT `stopSharingAfterTheGame_…`, `AfterGameTest` | ✅ |
| Host gone without stopping (phone off, out of range) | After 20 s the guest's Game over offers the same options; it keeps reconnecting (a next game still comes along) | `AfterGameTest`; manual (timer) | manual |
| Pause (join elsewhere, Try again) | No `ended`: guests keep trying | MST `aPausedSession_…`, TPS `aPausedShare_…` | ✅ |
| Start own game from a joined copy | Ticked players saved to the list (by name, else unhidden), local game, old session left | SRT `stopSharingAfterTheGame_…`, `playersForOwnGame_…` | ✅ |

### Roles, codes and UI paths
| Case | Expected | Covered by | Status |
|---|---|---|---|
| Role switch: a host joins another game / a guest shares its own game | Over the radio a phone has one role. Joining **pauses** sharing (radio off, saved session and QR code kept; opening the game again shares it with the same code, decided 2026-10-19), and sharing leaves the joined game. The debug demo does both in-process | TPS `roleSwitch_joiningPausesSharing_…` | ✅ (field bug 4) |
| Same code scanned twice | Joined: nothing happens. Not connected ("Join again"): a fresh radio link for the same session, no Leave, outbox and claims kept. Refused or removed: it joins afresh | TPS `joinAgain_withTheSameCode_…`, `removedPhone_…` | 🛠 (Join again was a no-op while disconnected; field bug 5 covered only REJECTED) |
| Guest Home, Resume card, reconnect | The Resume card opens the joined round screen, which rejoins | Manual (UI) | manual |
| 20 s offline warning, Join again | "Not connected · this is only a copy" and Join again lead to the QR scanner and a reconnect | Manual (timing and camera) | manual |
| Permissions declined, then granted in the settings | The share sheet and Join screen show Allow / Try again; back from a settings screen they opened, one fresh try (`OnReturnFromSettings`, §6.3.1) | Manual; Location off → on checked on the emulator | manual |
| Nearby says a permission is missing that our check finds granted (Samsung field report) | `NearbyRefused(permission, code)`, App settings + Try again, no loop (it flickered "Connecting" ↔ "permissions") | NTT `nearbyNamingAGrantedPermission_…` | 🛠 |
| Location off (blocks discovery), Bluetooth / Wi-Fi off (hints), radio errors, 8008, host not found | NeedsSetting / hint with the settings button; at most 6 failed tries, then Try again; 8008 cleared once; "not found yet" after 20 s | NTT, NPT, `RadioTextTest` | 🛠 |
| App language changed mid-session | The activity is recreated, the sessions live in the app-scoped `ShareRuntime`, and the texts switch | Manual | manual |
| Two games on one phone (host one, open another) | Sharing follows the game it was started for; sharing another stops the first | Manual | manual |

**Two-phone checklist (manual only):** camera restore after process death (guest and host; e.g. `adb shell am kill` with the camera open); permission revoked mid-session; the 20 s warning and Join again (host app force-stopped, then started); the Resume card on the guest; declined permissions, then the settings, then back; a language switch mid-game; a role switch between host and guest over the radio; stop sharing, then check that the guest stays out; remove a phone, then rejoin by scanning.

---

## 11. Test radio over TCP and the multiplayer release suite (debug builds only)

Nearby doesn't run between emulators, so debug builds of the Play flavor carry a **test radio over
TCP** that plugs in under the same `HostTransport` / `ClientTransport` interfaces. Everything above
the transport (ShareRuntime, sessions, the UI: Share → QR / link → Join → claim → play) runs
unchanged on top. Release builds and the foss build don't contain it (`src/mptest`, added by
`app/build.gradle.kts` to play debug variants only; checked with a release build: no `mptest`
classes in the dex, no INTERNET permission in the merged manifest).

**Pieces** (`app/app/src/mptest/java/net/moesli/scan7/mptest/`):
- `TcpTransport.kt`: `TcpHostTransport` (listens on `bind:port`, one acceptor thread, per-link
  reader thread + writer executor, callbacks posted to the session thread) and
  `TcpClientTransport` (keeps its link like the Nearby client: drop → `onDisconnected`, retry with
  backoff 0.5/1/2/4 s, `onConnected` again; `NotFound` after 20 s; a rejected proof stops at
  `Failed(REJECTED)`). Wire: guest sends `S7T1` + the `JoinAuth` request name (token proof, as on
  Nearby), host answers 1 (accepted) / 0 (rejected) or closes without an answer (unreachable);
  then length-prefixed frames carrying the unchanged protocol frames. The guest says "connected"
  only after the host's byte (an adb forward accepts sockets even when nothing listens behind it).
- `TcpFaults`: per process (`TcpFaults.app`) or per JVM test phone: `delayMs` (latency per frame,
  order kept), `refuse` (host: attempts dropped unanswered; guest: every try fails), `loseIncoming`
  (drop the next N frames: the session resyncs), `dropAll()` (break every link now).
- `MpTestRadio` (in front of the Play `Radio` via `AppGraph.radioOverride`, installed by the
  `MpTestInit` content provider, so main code never references it): TCP when switched on, else
  Nearby. No permissions or settings needed for TCP; frames are logged like Nearby's (`Scan7Frames`,
  `files/logs/nearby_log.txt`).
- `MpTestReceiver`: the harness's remote control, protected by `android.permission.DUMP` (adb only):
  `adb shell am broadcast -f 0x20 -n <pkg>/net.moesli.scan7.mptest.MpTestReceiver --es op <op> [--es k v]`,
  answers JSON in `data="…"`. Ops: `tcp` (on, port, host, bind), `fault` (delay, refuse, lose, drop,
  reset), `limits` (shorter §4.9 limits in ms: hostIdle, guestLost, continue, finishedContinue), `profile`, `newgame`, `movenew`, `host`, `retryhost`, `stophost`, `join`, `retryjoin`,
  `claim`, `addme`, `hostclaim`, `leave`, `removeguest`, `clearrefusal`, `clearclaim`, `score`,
  `bust`, `undobust`, `reset`, `close`, `next`, `closenext`, `reopen`, `endgame`, `adjust`, `swap`,
  `addplayer`, `removeplayer`, `playagain`, `avatar`, `savedplayers`, `state` (what the phone shows:
  host roster, guest status / me / scans / refusal / claim rejection / formerMe, both games' rounds,
  results, totals, avatars). They call the same repository / ShareRuntime methods as the screens.

**Networking** (two emulators, also through the mini SSH tunnels): the host phone listens on
`0.0.0.0:47070`; `adb -s HOST forward tcp:47071 tcp:47070` makes it reachable on the Mac;
`adb -s GUEST reverse tcp:47070 tcp:47071` gives the guest `127.0.0.1:47070`. Emulator + a real phone
on the same Wi-Fi: set the guest's `host` to the host phone's IP instead (`--es op tcp --es host …`;
Android 17 then also needs the local-network permission).

**Harness** (`app/app/src/mptestTest/java/net/moesli/scan7/mptest/`, compiled into the debug unit
tests): `device/MpRig.kt` (`MpDeviceTest`: fresh phones per scenario with `pm clear` + permissions +
test radio on + My profile, a host game opened on its round screen and shared, the guest joined by
the deep link; `Phone` = control receiver + UI Automator dumps / taps by text or content
description; `FakeGuest` = a real `ClientSession` + `TcpClientTransport` on the JVM, through the
same forward, for 3–11 phones and exact timing), `device/*DeviceTest.kt` (the scenarios),
`TcpTransportTest` (the transport on JVM sockets). Device tests are skipped unless
`SCAN7_MP_HOST` / `SCAN7_MP_GUEST` are set. On a failure both phones' connection log, state JSON,
screen texts, screenshot and logcat go to `app/app/build/mptest/<Test>/<method>/`.

**Run:** `scripts/mp-tests.sh --install` (build + install `.tcp` on emu-1 + emu-2, run all),
`scripts/mp-tests.sh JoinDeviceTest` (one class), `scripts/mp-tests.sh --uninstall` (clean up).
Other devices: `HOST=emulator-5554 GUEST=emulator-5556 scripts/mp-tests.sh …` (two emulators on the Mac; same adb forward / reverse ports; a phone only with `ALLOW_PHONE=1`).
The JVM parts (`TcpTransportTest`, `multiplayer/MultiplayerReleaseTest`: deterministic races on
`FakeNetwork`) run with `./gradlew testDebugUnitTest`.

**Known bugs** stay as tests marked `@KnownBug("MP-n")` (`testing/KnownBug.kt`): reported as
skipped while the bug reproduces, failing once it is fixed (remove the mark with the fix). The list
with steps and logs: [TEST_FINDINGS.md](TEST_FINDINGS.md) § Multiplayer.
