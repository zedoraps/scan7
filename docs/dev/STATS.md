# Stats, highlights and the Rewind story

What the app makes of its stored games, where it shows it, and why. Code: `stats/` (plain Kotlin:
`computeStats`, `gameHighlights`, `gameStory` / `statsStory`, `countedSince`, `bannerCandidates` /
`bannerDeck`; JVM tests `StatsTest`, `StatsSinceTest`, `BannerFactsTest`), `ui/stats/` (screens,
Canvas charts, Home banner; `HomeBannerUiTest`). No DB change: everything is computed from the past
games (`GameRepository.pastGames` → `GameState`), so edits and adjustments show at once.

## Where
| Place | What | Why there |
|---|---|---|
| **Home** | One card under the Resume card (plain surface next to a Resume card): the last game night ("Sat, Nov 21 · 4 games · Mia won 2"), with more to tell the **rotating facts** (see "Home banner"). Opens Stats, or the player's page for a fact about one player. | One line of bragging at a time; Home stays the history |
| **Game over** | "Rewind this game", then below the standings **The race** (total per round, one line per player) and at most three **Highlights** | The moment everybody looks at the phone |
| **Stats** | Filter All time \| Last night and per game; totals; podium + wins ranking; bust rates; records; "Rewind …"; at the very end "Reset statistics" | The long view |
| **Player page** (tap a ranking row) | Wins, win rate, points per round, bust rate; places of the last 10 games; how the rounds end (BUST or points in tens); records; head-to-head | "How am I doing?" |
| **Rewind** | Tap-through story of a game, the last game night or all games | Fun end of the evening |

Older finished games: **Rewind** in their scoreboard's header (joined copies keep "Save players" there) and **Rewind this game** in Home's long-press menu (TalkBack: custom action). Abandoned games have none (no winner).

The race and highlights are not on the scoreboard: it is a working table (edit cells); they are on Game over, and the race is a card of the story.

## What counts
- **Rounds** (rounds, busts, bust rate, best round, points per round, Flip 7s, streaks, lucky number): every closed round, also of **abandoned** and **solo** games: those rounds were really played.
- **Games** (games, wins, win rate, totals, finishes, comebacks, places, head-to-head): **finished** games with two or more players and a winner. Ended early counts (its leaders won), unless nobody had points yet; a shared win is a win for each. Players tied for the most wins are all named and crowned.
- **Joined copies don't count.** They belong to the host's phone, and their players are separate, hidden player rows here: counting them would split people in two. Game over of a joined game still has its race, highlights and Rewind, but no personal bests.
- Players who **left** keep their rounds; they have no place, no win and no head-to-head in that game. A late joiner's race line starts where they joined. The best streak of one player stays within one game.
- Every number uses `GameState` (`roundPoints`, `totals`, `winners`), so Brutal mode's moved bonus, Skyjo's doubled ender and adjustments count as on the scoreboard.
- **Skyjo** (lowest wins): best round and total are the lowest; no busts, streaks or histogram. With "All" and several games, point records come from the highest-wins games only.
- A **Flip 7** is known only when the row's cards are (scan or typed cards), not for typed totals.
- **Game night** = games with less than 6 hours between them (`NIGHT_GAP_MS`), so an evening past midnight is one night. End of an abandoned game = its last closed round, not the day it was abandoned.
- **Last game night** is the newest night of the chosen game; its date stands under the filter and on the player page.
- **Minimums**: bust rate 10 rounds, rivals 3 games together, bust streak 3, hot streak 5, photo finish ≤ 10 points (the story tells a close finish only then; the record list shows any).
- **Comeback**: the winner was behind by a quarter of the target, at least 40 points, after round 2 or later (after round 1 everybody is behind somebody's lucky start).
- **Rivals**: the pair that met most often among the close ones (ahead and behind at most a third of their games apart), not the most lopsided pair.
- **Most careful**: strictly below the bust magnet's rate.

## Reset statistics
Stats → at the very end **Reset statistics** → confirmation (warning style) → from now on only new games count. **Nothing is deleted**: the app stores one moment (settings key `stats_since`, epoch ms; no schema change) and leaves the games from before it out. Resetting again moves the moment.

- **Counts** = the game **ended** at that moment or later (`GameState.endedAt`, `countedSince`). A game still running at the reset counts **as a whole** when it ends, also the rounds played before. An abandoned game ended with its last closed round (as everywhere here), so an old game that is abandoned by the next New game doesn't sneak in. Editing an old game doesn't bring it back, unless the edit reopens it and it ends again.
- **Uses it**: Stats, player pages, Home's card and facts, the Rewind of the last night and of all games (its intro and shared cards say "Since Nov 23, 2026", the button "Rewind your games"; the filter says "All games" instead of "All time").
- **Doesn't**: a single game's race, highlights (personal bests included) and Rewind, the history, solo bests, the pickers' RECENT.
- **Visible and undoable**: Stats shows "Since Nov 23, 2026" on top (the player page in its subtitle) with **Count all games**, which undoes it at once, without a question but with an Undo (snackbar) that brings the date back (the empty string is stored).
- **Right after it** Stats says "Fresh start: your next game shows up here." with the date and Count all games, and Home keeps its card ("Fresh start: your next game counts."), so the undo stays reachable. Without any past game of this phone there is no card, as before.

## Home banner
The Home card tells one fact at a time once there are **two or more**; with only the last game night it is the plain card as before. Facts in `stats/BannerFacts.kt` (plain Kotlin), UI in `ui/stats/HomeBanner.kt`, sentences in `strings_banner.xml` (three per fact, EN + DE; playful, never mean, names instead of pronouns, two lines on a 360 dp phone with a short name).

| Fact | From |
|---|---|
| Last game night | always (date, games, most wins) |
| Hot streak | 5 rounds without a bust up to now, over all games (the record counts within one game) |
| Winning streak | the last 2 games won (shared wins count), 3 games with others in all |
| Watch out | best average of the last 20 rounds (10 at least, highest-wins games): 3 points or 10 % ahead of the next player, 2 points or more (Brutal mode's negative averages tell nothing) |
| High roller | the highest bust rate, 30 % or more of at least 10 rounds, alone |
| Safe hands | the lowest bust rate (10 rounds), alone, 10 percentage points below the highest; praise, so no bust rate next to it |
| Comeback | the biggest of the newest games, else of all; 3 games |
| On the throne | alone with the most wins of the last game night, 2 or more |
| Rivals | as in Stats (3 games, close) |
| Biggest round | 20 rounds in all, 2 points or more, nobody else with the same points |
| On the verge | one win behind the only leader · one win before 5, 10, 25 … · 3 busts before 25, 50 … (two tied leaders: "Tied at the top") |
| Milestone | the next game is number 10, 25, 50 … |
| Made it | on the last game night: win number 5, 10, 25 … or game number 10, 25 … |
| Due for a win | 5 games since the last win, and twice as many as players at their tables on average; never for somebody who hasn't won yet |
| New at the table | 1–2 games, the first among the newest 3, at a table with 3 games before; nobody who played before a reset |
| Most Flip 7s | 3 or more, alone |
| Less is more (Skyjo) | the lowest average of at least 10 rounds, 1 point below the next |
| Always in | 5 games, the last among the newest 5; **only** for players without any other fact |

- **Facts about now** (streaks, watch out, verge, due, milestone) need the player's last game among the **newest 5** games. No hot streak for players of a running game (it isn't counted yet and may have ended the streak). Ties name nobody; "Neck and neck" only with at most one game between rivals. Deleted players stay in Stats but not in the banner. Joined copies and games before a reset don't count.
- **Choice** (`bannerDeck`): the last night plus at most seven, each kind once, nobody more than twice, at most one bust tease per player (high roller, bust milestone) and one fact about winning lately (throne, winning streak, win milestone made: the last night's line tells it too). Players without a fact first, recent before eternal, the rest by a seed; "Always in" makes sure everybody who comes regularly turns up sometimes.
- **Order**: every visit to Home starts with the last night; then recent facts, the rest by the seed (app start + day), nobody twice in a row if it can be helped; no repeats until all were shown. The same seed and games give the same facts and sentences. The facts are worked out after Home is there (until then the plain card with the same line); coming back they are there at once.
- **Moving**: next fact after 6 s with a 350 ms slide; swipe for the next or previous one; the dots show where. All facts have the height of the longest one: two lines at the default font size, more at large ones; from 1.5 the avatars go above the sentence, which has at most three lines and shrinks to fit.
- **Standing still**: while touched, while Home isn't in front, behind a menu or dialog (no window focus), with "Remove animations" or a screen reader (then there is no pause button, a swipe or "Next fact" changes it), after two rounds without a swipe (nobody is looking; a new visit, a swipe or Play starts it again), and with the **pause button** next to the dots (WCAG 2.2.2; the choice is kept, settings key `home_banner_paused`).
- **TalkBack**: one button ("Stats. Hot streak, 7. Mia: 7 rounds …") with the actions "Next fact" and "Open stats"; a live region only with a screen reader, where only the user changes it.
- **Back** from a fact's player page leads Home; Stats is one swipe (the last night) or the TalkBack action away.

## Chosen, and what real data says
Judged on a real local history of about 20 games (its values stay private, so no numbers here):
- **Race chart, lead changes, comeback, photo finish**: the best of all. Winners often come from far behind and several games end within a few points.
- **Busts** (rate, streaks, magnet, careful one): frequent, and the rates differ a lot between players, so the ranking means something early.
- **Best round, highest total, Flip 7s**: rare enough to brag about.
- **Wins / win rate / podium**: thin with few finished games, but the first thing people ask for. The row says "2 of 6", so a small sample is visible.
- **Head-to-head / rivals**: needs a few evenings; only from three games together.
- **Lucky number**: the Flip 7 number card seen most in scored rows **for its copies in the deck** (twelve 12s, one 1), from 5 times. Only Flip 7 rows: the app has no card counts for With a Vengeance.

Rejected: favourite seat (the host's order, not luck) · fastest game / time per round (a closing time is not a playing time; games stay open for days) · time of day · card counts per player (only about half the rows have cards) · bust cause (a one-tap bust has no cards) · column clears in Skyjo (not stored) · win streaks (too few games) · Elo.

Later, with more data: month and year views, a year in review, win streaks, Skyjo ender penalties.

## Look
- Tokens only, both light and dark, every palette. Big numbers Unbounded, labels DM Mono. Text never wears a player color.
- **Identity is never color alone**: each race line carries the player's avatar at its head (moved apart when they collide, with a connector to the line's end) and the legend names everyone; a tap on a name dims the other lines. Light palettes put a dark casing under the pale avatar colors. Bust bars, columns and cards are magenta with the word.
- Charts are Compose Canvas / boxes, no library. The race draws itself when it scrolls into view (once per visit), bars grow once. "Remove animations" makes Compose jump to the end.
- TalkBack: the race reads rounds, lead changes and final totals; the histogram, places, records and rows are one sentence each; ranking rows are buttons.

## Rewind story
Full-screen cards: progress bars on top, kicker, avatars, big number, one playful line.
- **Tap** right two thirds = next (on the last card nothing: only Done closes, armed after 400 ms, so a quick tap can't go through to Game over's New game), left third = back, **hold** = pause, **swipe down** (on a card that scrolls: from its top) or Back = close. The same as visible buttons: pause, close, Back, Share, Next.
- Cards move on after 6 s (the race 8 s). With "Remove animations" or touch exploration **nothing moves by itself** and the cards are static. The last card stays.
- Big numbers count up and land with one haptic tick (the system's touch feedback setting applies; none when static). The winner card shows only "And the winner is…" for a second, then avatar, crown and confetti. Streak cards show the player's rounds as ✓ / ✕ chips (a game's Rewind only).
- No player gets two cards in a row if it can be helped; a player's bust streak goes on their most-busts (or magnet) card. A night's / all games' story has at most 10 cards.
- TalkBack reads each card as one live region that stays while the cards change ("Card 2 of 8. Biggest round. 78. Round 5. …").
- **Game**: intro · biggest round (or personal best) · most busts · bust streak · hot streak · Flip 7s · the race (animated) · comeback · photo finish · winner. **Night / all games**: intro · best round · bust magnet · most careful · streaks · lucky number · Flip 7s · comeback · closest finish · rivals · most wins. Only cards with something to tell; the winner is always last (a solo game ended early: "Ended after N rounds", without crown and confetti). The Flip 7 card names the players with the most.
- Lines are string templates (EN + DE, "du", teasing but kind), picked by a seed from the game ids, so a story reads the same every time.
- **Share** renders the card, signed with the wordmark and the date ("All games" for the all-games story), to a PNG in the app's cache and opens Android's share sheet (`FileProvider`, only that folder). No permission, no network; nothing leaves the phone unless the user picks an app (docs/privacy.md). Every share gets its own file; files older than an hour are deleted on the next share. The GPU captures the card; where it can't (Android then returns no bitmap: ATD emulators, a lost GPU context) the card is drawn in software. If that fails too, a snackbar says so.
- The cards are made once when the story opens, so nothing changes mid-story. A guest whose host starts the next game follows it from the story too.
