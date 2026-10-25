package net.moesli.scan7.ui.solo

import net.moesli.scan7.R
import net.moesli.scan7.game.BrutalOptions
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import net.moesli.scan7.multiplayer.JoinMatch
import net.moesli.scan7.ui.text.UiText
import net.moesli.scan7.ui.text.uiPlural
import net.moesli.scan7.ui.text.uiText

/*
 * Home → Solo challenge: its own short setup (who, game, Brutal mode, target → Start), apart from
 * New game (which is for two or more). Plain Kotlin, JVM unit tested (SoloSetupTest).
 */

/**
 * Who the setup starts with, the first of these that is still in [players]: [preferred] (Game
 * over / history "Same players" of a solo game), My profile's player ([profilePlayer]), the last
 * solo game's player ([lastSoloPlayer]); else `null` (the player list is shown to pick from).
 */
fun defaultSoloPlayer(players: List<Player>, preferred: Long?, profilePlayer: Long?, lastSoloPlayer: Long?): Long? {
    val stored = players.mapTo(HashSet()) { it.id }
    return listOf(preferred, profilePlayer, lastSoloPlayer).firstOrNull { it != null && it in stored }
}

/**
 * My profile's player among the stored [players]: one aliased to the profile ([aliases], from
 * joining / "Add me"), else the first with the profile's [profileName] (trimmed, ignoring case);
 * `null` without a profile or a match.
 */
fun profilePlayer(players: List<Player>, profileName: String?, aliases: Set<Long>): Long? {
    if (profileName == null) return null
    return players.firstOrNull { it.id in aliases }?.id
        ?: players.firstOrNull { JoinMatch.sameName(it.name, profileName) }?.id
}

/** What the setup's game choice starts with: [game] (solo game played again), else the last solo game's, else the first of [games]. */
fun defaultSoloKind(games: List<GameKind>, game: GameKind?, last: GameState?): GameKind =
    listOfNotNull(game, last?.kind).firstOrNull { it in games } ?: games.first()

/**
 * Brutal mode to start with for [kind]: [brutal] if given, else the last solo game's if it was the
 * same game; off for games without it. Never "−15 for another player" (nobody else plays).
 */
fun defaultSoloBrutal(kind: GameKind, brutal: BrutalOptions?, last: GameState?): BrutalOptions = when {
    kind != GameKind.VENGEANCE -> BrutalOptions.OFF
    brutal != null -> brutal
    last?.kind == GameKind.VENGEANCE -> last.brutal
    else -> BrutalOptions.OFF
}.forPlayers(1)

/** "Your best: 7 rounds" for the player's [best] at this game and target, `null` without one. */
fun soloBestLine(best: Int?): UiText? = best?.let { uiText(R.string.solo_best, uiPlural(R.plurals.rounds, it)) }

/** The hint over Start: "Pick who plays." while nobody is picked (but players exist), else `null`. */
fun soloStartHint(selected: Long?, hasPlayers: Boolean): UiText? =
    if (selected == null && hasPlayers) uiText(R.string.solo_pick_player) else null
