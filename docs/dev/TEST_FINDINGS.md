# Test findings

Bugs and open questions found by the release test suites. Each bug has a test that states the
spec's expectation and is marked `@KnownBug("<id>")` (`app/app/src/test/.../testing/KnownBug.kt`):
while the bug reproduces the test is reported as skipped ("KNOWN BUG …"), once it is fixed the test
fails and asks for the mark to be removed. Fix the app, remove the mark, move the entry to "Fixed".

## Multiplayer

- **Flaky (2026-10-26):** `ConnectionDeviceTest.hostRemovesAPhone_itIsToldAndStaysOut_untilItScansTheCodeAgain` sometimes times out at "back in after scanning" (the guest's deep link is swallowed on the 2 GB emulator); passes on rerun. Infrastructure, not an app bug.

Suites (docs/dev/MULTI_DEVICE.md §11): device scenarios on two emulators over the TCP test radio
(`scripts/mp-tests.sh`, `app/app/src/mptestTest/.../device/*DeviceTest`), deterministic races on
`FakeNetwork` (`multiplayer/MultiplayerReleaseTest`, JVM) and the transport itself
(`mptest/TcpTransportTest`, JVM). Evidence of a failing device scenario (both phones' connection
log, state JSON, screen texts, screenshot, logcat) lands in `app/app/build/mptest/<Test>/<method>/`.

**Last run (2026-10-26, emu-1 + emu-2, debug `.tcp`, after the MP-4…MP-7 / Q-2 UI / Q-4 fixes):**
device scenarios 73: all pass, ~18 min (one earlier run had one flake, `hostRemovesAPhone_…`: the
guest's deep link after the removal was swallowed; passed on rerun).

**Previous run (2026-10-25):** 124 cases. Device scenarios 71: 66 pass,
4 known bugs (MP-4, MP-5, MP-6, MP-7), 1 infrastructure flake (the 2 GB guest emulator's low-memory
killer took the app right after joining; passed on rerun), ~23 min. `MultiplayerReleaseTest` 42:
36 pass, 6 known (MP-1 ×2, MP-2, MP-3, Q-1, Q-2). `TcpTransportTest` 11: pass.
After fixing MP-1, MP-2, MP-3 and implementing the Q-1 / Q-2 decisions (2026-10-25, JVM):
`MultiplayerReleaseTest` 47 cases (new ones for the fixes), all pass, none known.

Severity: **high** = wrong game data or a broken flow in normal play; **medium** = a visible
wrong behaviour with a workaround; **low** = latent (no UI path today) or cosmetic.

### MP-1 · A guest's own quick correction is refused as "Already scored" (high) · fixed 2026-10-25
- **Tests:** `MultiplayerReleaseTest.ownCorrectionBeforeTheFirstEchoArrives_isNotStale`,
  `….offlineScanThenOfflineCorrection_bothSentOnReconnect_theCorrectionStands`.
- **Spec:** rule 6 / §3: a guest may edit, rescan and reset its own entries of the running round;
  §4.2.3: STALE only when the result "changed after the guest's baseSeq (another phone scored that
  player, or the round was closed)".
- **Expected:** guest scores Anna 10, then corrects to 20 before the host's event for the 10 came
  back (or scores and corrects while offline; both go out on reconnect) → Anna = 20, no refusal.
- **Actual:** the correction is refused `STALE` with author = the guest itself, Anna stays 10; the
  phone shows "Already scored by Anna's phone" (its own name).
- **Why:** `HostSession.onIntent` checks `lastTouched[key] > baseSeq` without looking at who
  changed it; the guest's own first intent (applied in between) makes its second one stale.
- **Steps:** JVM test above (exact interleaving). On devices: put the guest offline
  (`fault refuse+drop`), score Anna twice, reconnect.
- **Fixed:** `HostSession` keeps who last changed each result next to the seq (`Touch(seq, by)`,
  saved with the session as `TouchedResult.by`), and an intent is stale only if that change came
  from another device (the host, another phone, or unknown: `floorSeq` / older saved sessions). A
  phone's intents arrive in order with growing base seqs, so a foreign change before its own applied
  one was within that intent's base already. Real conflicts stay refused
  (`ownEarlierEntry_thenTheHostChangedIt_…`, `anotherPhonesEntryInBetween_isStale_…`); the `by`
  survives a host restart (`ownOfflineCorrection_survivesAHostRestartInBetween`). MULTI_DEVICE.md §4.2.3.

### MP-4 · After a host restart, sharing resumes only once the round screen is opened (medium) · fixed 2026-10-26
- **Test:** `ConnectionDeviceTest.hostReopensTheAppToHome_sharingResumesWithoutOpeningTheRound`.
- **Spec:** U12 "The game is in the host's DB. Reopening Scan7 resumes sharing with the same QR,
  and guests reconnect"; §4.6 "When the host shares again, the session resumes".
- **Expected:** the host app is killed and opened again (lands on Home) → it shares the saved
  session again, the guests come back.
- **Actual:** nothing happens until the host taps Resume (`RoundRoute` / Game over resume the
  saved session; Home doesn't). Guests show "Not connected · this is only a copy · Join again" and
  keep trying.
- **Steps:** host shares, guest joined; `adb shell am force-stop <pkg>` on the host; start the app
  again; wait 15 s.
- Could also be read as "reopening the game": see question Q-3.

### MP-5 · "Stop sharing" on the round screen shares again at once with the same code (high) · fixed 2026-10-26
- **Test:** `ConnectionDeviceTest.stopSharing_guestsAreTold_andTheOldCodeNoLongerWorks`.
- **Spec:** §4.6 / §10 "Host stops sharing: the radio stops, every phone is disconnected, and
  nobody gets back in with the old code"; "Then the radio stops (no advertising) and the session row
  goes, so the next share is a new QR".
- **Expected:** after Stop sharing the guest is `ENDED` (✓) and scanning the old code again doesn't
  get it back in; the host isn't sharing.
- **Actual:** the host is sharing again with the **same** code right after stopping, and the
  guest that scans the code again is back in the game (`host-state.json`: same link, guest
  connected).
- **Why:** `ShareRuntime.stopHostingNow` sets `hosting = null` and calls `session.end()`, whose
  broadcast publishes `host = null`; it then waits `END_FLUSH_MS` (500 ms) before deleting the
  `share_sessions` row. The round screen's auto-resume (`RoundRoute`: `LaunchedEffect(host == null)`
  → `shareSession(gameId)?.role == "HOST"` → `host(gameId)`) runs inside that window, finds the row
  and shares the same session again. The Game over screen's resume effect (AppNavHost) has the same
  window.
- **Steps:** host on the round screen, guest joined; Share sheet → Stop sharing (the test uses the
  same `stopHosting()` call); check the share icon / `state` on the host; scan the old QR on the guest.
- **Fix idea:** delete the session row (or mark the game "stopped") before publishing / before the
  flush delay, or make the resume effects ignore a game whose stop is in progress.

### MP-2 · "Add me to the game" sent twice seats the player twice (medium) · fixed 2026-10-25
- **Test:** `MultiplayerReleaseTest.addMe_seatsTheProfile_once_evenIfSentTwice`.
- **Spec:** rule 28 (c): Add me seats the profile in the running round as **a** new open player.
- **Expected:** a second `claim{addMe}` from the same phone (double tap on Done, a resend) doesn't
  seat a second "Dora".
- **Actual:** two "Dora" players at the table (the second is a new stored player too, because
  `playerFor` excludes the seated one).
- **Fixed:** `HostSession.onAddMe` seats a profile once: if a seated player is aliased to the
  profile and no other phone is them, a repeated Add me claims that player again (the phone that
  already is them just gets the roster) instead of seating a new one. Also
  `addMe_againAfterAReconnect_claimsTheSeatedPlayer_noSecondSeat`.

### MP-7 · The host's Close round confirmation doesn't say a guest is still scanning (medium) · fixed 2026-10-26
- **Test:** `RoundDeviceTest.hostCloseRoundConfirmation_saysWhoIsStillScanning`.
- **Spec:** §2 Round screen host: "Close round: if a guest still has an open player, the existing
  confirmation adds 'Anna's phone is still scanning Ben.'"
- **Actual:** the dialog only says "Nobody has been scored yet – mark everyone BUST?" (no string
  for the guest line exists).
- **Steps:** guest Anna joined (scans Anna, open); host taps Close round.

### MP-3 · Closing and reopening a round takes the guests' entries away from them (low, latent) · fixed 2026-10-25
- **Test:** `MultiplayerReleaseTest.reopenedRound_guestMayEditItsOwnEntryAgain`.
- **Spec:** rule 6: a guest edits its own entries of the running round.
- **Actual:** `CloseRound` touches every result as the host (`trackAuthors` with `by = host`), so
  after `ReopenRound` the guest's entry counts as the host's and its edit is refused.
- **Reachability:** no screen calls `GameRepository.reopenRound` today (the host's round screen
  moves to the next round at once), so this only matters once reopening exists.
- **Fixed:** `trackAuthors` (host and guests) keeps the author of a result the action left as it was
  (closing keeps scored / bust entries unchanged; only open players become BUST, and reopening turns
  those back to open), so after a reopen the guest's entry is its own again on both sides.

### Fixed (2026-10-26)
- **MP-5 · "Stop sharing" on the round screen shared again at once with the same code (high).**
  Cause: `ShareRuntime.stopHostingNow` published `host = null` (via `HostSession.end()`) and waited the
  500 ms radio flush before deleting the `share_sessions` row; the round screen's / Game over's
  auto-resume found the row in that window. Fix: the row is deleted first (and the stopping session
  is never written back, `Hosting.stopping`), before anything says this phone stopped sharing.
  Tests: `ConnectionDeviceTest.stopSharing_guestsAreTold_andTheOldCodeNoLongerWorks` (device, mark
  removed), `ShareRuntimeTest.appStart_resumesTheSavedHostSession_sameCode_butNeverAStoppedOne` (JVM).
- **MP-4 · Sharing resumed only once the round screen was opened (medium).** Decided (Q-3): a saved
  host session resumes **on app start**. `ResumeSharingOnStart` (AppNavHost, on every resume while
  the radio permissions are missing) → `ShareRuntime.resumeSavedHost`: the newest saved session, if
  it is a host one, shares again with the same code. Tests:
  `ConnectionDeviceTest.hostReopensTheAppToHome_sharingResumesWithoutOpeningTheRound` (device, mark
  removed), `ShareRuntimeTest.appStart_resumes…` (JVM).
- **MP-7 · The host's Close round confirmation didn't say a guest was still scanning (medium).** The
  confirmation adds one line per connected guest phone with open players it scans ("Anna's phone is
  still scanning Ben." / "Annas Handy scannt noch Ben.", `confirm_close_round_still_scanning`,
  `stillScanning` in RoundShare.kt). Tests: `RoundDeviceTest.hostCloseRoundConfirmation_saysWhoIsStillScanning`
  (device, mark removed), `ConfirmationsTest.closeRoundSaysWhichGuestPhoneIsStillScanning`,
  `RoundShareTest.hostCloseRound_namesTheConnectedGuestPhonesThatStillScan` (JVM).
- **MP-6 · `GameRepository.addPlayerToGame` hung while shared (low, latent).** The routed action ran
  inside `db.withTransaction`; now the player is read first and the action is applied outside a
  transaction, like `changePlayers`. Test: `GameDeviceTest.addPlayerToGame_whileSharing_doesNotHang` (mark removed).
- **Q-4 (decided) · The host is its "My profile" player** when that player is in the game and no
  other phone is them (`ShareRuntime.claimOwnProfile`, on sharing a fresh session and on each new
  game); guests show "Philip" instead of "Host", joined copies record the host's name. Tests:
  `JoinDeviceTest.hostIsItsProfilePlayer_guestsSeeItsName` (device),
  `ShareRuntimeTest.hostIsItsProfilePlayer_whenThatPlayerPlays` (JVM);
  `ScoringDeviceTest.guestNeverReplacesAValueTheHostEntered_andIsToldWhy` now expects "Philip's phone".
- **Q-2 (decided, UI part) · "You are" on the share sheet** greys out players that already are another
  connected phone, named by that phone ("Anna, on Anna's phone"). Tests:
  `JoinDeviceTest.hostCantPickAGuestsPerson_inYouAre` (device), `ShareSheetUiTest` (JVM). The session
  side (`MultiplayerReleaseTest.hostTakingAGuestsMe_guestIsAskedWhoItIsNow`) is HostSession work.

### Open questions (spec ambiguous)
- **Q-1 · Same profile on two phones, both "Add me".** Decided 2026-10-25 (user): the second
  request is **declined** when a seated player with the profile's name (or aliased to it) already
  is another phone's `me`: `ClaimProblem.ALREADY_PLAYING` with the name ("Dora is already in the
  game on another phone." / "Dora spielt schon auf einem anderen Handy mit."); the phone can still
  pick "I'm one of these" or Just helping. Implemented in `HostSession.onAddMe`; tests
  `addMe_sameProfileOnTwoPhones_secondIsRefused_andMayPickSomeoneElse`,
  `addMe_otherProfileWithTheNameOfAnotherPhonesMe_isRefused`. MULTI_DEVICE.md rule 28.
- **Q-2 · The host takes a guest's `me`.** Decided 2026-10-25 (user): the share sheet's "You are"
  doesn't offer a player who already is a guest's `me` (UI: separate change), and
  `HostSession.claim` refuses such a `me` anyway (returns `false`, nothing changes; the host's
  claims still win for scans), so no guest is left a nameless "Joining…" phone. Test
  `MultiplayerReleaseTest.hostTakingAGuestsMe_isRefused_theGuestStaysThatPlayer`. MULTI_DEVICE.md §4.3.
- **Q-3 · What does "reopening Scan7" resume (U12)?** Decided 2026-10-26 (user): a saved host session resumes on app start (`ResumeSharingOnStart`, see MP-4); a deliberately stopped share never resumes (MP-5).
- **Q-4 · Host label.** Decided 2026-10-26 (user): the host is automatically its My profile player when that player is in the game (`ShareRuntime.claimOwnProfile` on a fresh session and each new game); "You are" can still change it. Guests see "Philip's phone", history rows get the host name.

### Checked and fine (highlights)
Join by link with profile auto-claim, Add me, I'm one of these + alias on rejoin, helpers, other
build / newer protocol / wrong token, late joiner, claim races (exactly one winner, the other asked),
force take-over, host claims win, Scan next on host and guest, concurrent scoring by 2–10 phones
(one value, the others told "Already scored by …"), host vs guest at the same moment, guest limits
(no close / adjust; only own entries), round closed / game ended while a guest is on manual entry
(refused with "The round was closed in the meantime", nothing lands in the next round), offline
outbox (sent once; stale ones refused), host and guest process death (same code, claims, outbox),
leave / rejoin, remove (stays out until it scans again), unreachable 20 s banner, latency 0.5–0.8 s
both ways, lost frames (resync), flapping links, 11-phone limit (helpers count; a known phone always
gets back in), Play again / next game without the guest's player ("Who are you now?"), lineup
changes, avatar rules, Save players, Take over as host.
