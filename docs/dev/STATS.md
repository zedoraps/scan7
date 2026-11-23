# Stats, highlights and the Rewind story

What the app makes of its stored games, where it shows it, and why. Code: `stats/` (plain Kotlin:
`computeStats`, `gameHighlights`, `gameStory` / `statsStory`; JVM tests `StatsTest`), `ui/stats/`
(screens, Canvas charts). No DB change: everything is computed from the past games
(`GameRepository.pastGames` → `GameState`), so edits and adjustments show at once.

## Where
| Place | What | Why there |
|---|---|---|
| **Home** | One card under the Resume card ("Sat, Nov 21 · 4 games · Mia won 2"; plain surface next to a Resume card). Opens Stats. | One line of bragging is enough; Home stays the history |
| **Game over** | "Rewind this game", then below the standings **The race** (total per round, one line per player) and at most three **Highlights** | The moment everybody looks at the phone |
| **Stats** | Filter All time \| Last night and per game; totals; podium + wins ranking; bust rates; records; "Rewind …" | The long view |
| **Player page** (tap a ranking row) | Wins, win rate, points per round, bust rate; places of the last 10 games; how the rounds end (BUST or points in tens); records; head-to-head | "How am I doing?" |
| **Rewind** | Tap-through story of a game, the last game night or all games | Fun end of the evening |

Not on the scoreboard: it is a working table (edit cells); the race is one tap away on Game over.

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
- **Tap** right two thirds = next (on the last card nothing: only Done closes, armed after 400 ms, so a quick tap can't go through to Game over's New game), left third = back, **hold** = pause, **swipe down** or Back = close. The same as visible buttons: pause, close, Back, Share, Next.
- Cards move on after 6 s (the race 8 s). With "Remove animations" or touch exploration **nothing moves by itself** and the cards are static. The last card stays.
- Big numbers count up and land with one haptic tick (the system's touch feedback setting applies; none when static). The winner card shows only "And the winner is…" for a second, then avatar, crown and confetti. Streak cards show the player's rounds as ✓ / ✕ chips (a game's Rewind only).
- No player gets two cards in a row if it can be helped; a player's bust streak goes on their most-busts (or magnet) card. A night's / all games' story has at most 10 cards.
- TalkBack reads each card as one live region that stays while the cards change ("Card 2 of 8. Biggest round. 78. Round 5. …").
- **Game**: intro · biggest round (or personal best) · most busts · bust streak · hot streak · Flip 7s · the race (animated) · comeback · photo finish · winner. **Night / all games**: intro · best round · bust magnet · most careful · streaks · lucky number · Flip 7s · comeback · closest finish · rivals · most wins. Only cards with something to tell; the winner is always last.
- Lines are string templates (EN + DE, "du", teasing but kind), picked by a seed from the game ids, so a story reads the same every time.
- **Share** renders the card, signed with the wordmark and the date ("All games" for the all-games story), to a PNG in the app's cache and opens Android's share sheet (`FileProvider`, only that folder). No permission, no network; nothing leaves the phone unless the user picks an app (docs/privacy.md). Every share gets its own file; files older than an hour are deleted on the next share. If it fails, a snackbar says so.
- The cards are made once when the story opens, so nothing changes mid-story. A guest whose host starts the next game follows it from the story too.
