package net.moesli.scan7.ui.text

import net.moesli.scan7.R
import net.moesli.scan7.game.Avatar
import net.moesli.scan7.game.AvatarCatalog
import net.moesli.scan7.game.BrutalOptions
import net.moesli.scan7.game.EnderPenalty
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.SoloResult
import net.moesli.scan7.game.TieRule
import net.moesli.scan7.scoring.Card
import net.moesli.scan7.scoring.CardKind
import net.moesli.scan7.scoring.RowScore

/*
 * UI text for plain game / scoring types (`game/` and `scoring/` stay free of text and Android):
 * card names, avatar names, the Second Chance line. JVM-tested through the XML strings.
 */

/**
 * Chip / box tag text: "7", "+4", "×2", "−6", "÷2", "13★" (Lucky 13), "Freeze", "Flip 3",
 * "2nd chance", "Back". An Unlucky 7 is a "7" and The Zero a "0" (they score as such; TalkBack
 * names them).
 */
fun Card.chipText(): UiText = when (kind) {
    CardKind.NUMBER -> if (this == Card.LUCKY_13) uiText(R.string.card_lucky_13_chip) else UiText.Raw(value.toString())
    CardKind.MODIFIER_PLUS -> UiText.Raw("+$value")
    CardKind.MODIFIER_TIMES2 -> UiText.Raw("×2")
    CardKind.MODIFIER_MINUS -> UiText.Raw("−$value")
    CardKind.MODIFIER_DIVIDE2 -> UiText.Raw("÷2")
    CardKind.ACTION, CardKind.BACK -> when (this) {
        Card.FREEZE -> uiText(R.string.card_freeze)
        Card.FLIP_THREE -> uiText(R.string.card_flip_three)
        Card.SECOND_CHANCE -> uiText(R.string.card_second_chance)
        Card.JUST_ONE_MORE -> uiText(R.string.card_just_one_more)
        Card.SWAP -> uiText(R.string.card_swap)
        Card.STEAL -> uiText(R.string.card_steal)
        Card.DISCARD -> uiText(R.string.card_discard)
        Card.FLIP_FOUR -> uiText(R.string.card_flip_four)
        else -> uiText(R.string.card_back)
    }
}

/** Spoken label for TalkBack: "7", "plus 4", "times 2", "minus 6", "divided by 2", "Lucky 13", "Freeze". */
fun Card.spokenText(): UiText = when (kind) {
    CardKind.NUMBER -> when (this) {
        Card.LUCKY_13 -> uiText(R.string.card_lucky_13)
        Card.UNLUCKY_7 -> uiText(R.string.card_unlucky_7)
        Card.THE_ZERO -> uiText(R.string.card_the_zero)
        else -> UiText.Raw(value.toString())
    }
    CardKind.MODIFIER_PLUS -> uiText(R.string.card_plus_spoken, value!!)
    CardKind.MODIFIER_TIMES2 -> uiText(R.string.card_times_two_spoken)
    CardKind.MODIFIER_MINUS -> uiText(R.string.card_minus_spoken, value!!)
    CardKind.MODIFIER_DIVIDE2 -> uiText(R.string.card_divide_two_spoken)
    else -> chipText()
}

/** Info line when a Second Chance cancelled duplicates: "Second Chance used · 7 counted once"; else null. */
fun RowScore.secondChanceText(): UiText? =
    if (cancelledDuplicates.isEmpty()) null else uiText(R.string.second_chance_used, cancelledDuplicates.joinToString(", "))

/** Display name of avatar color [id] ("Amber"; unknown ids → the first color's name). */
fun avatarColorName(id: String): UiText = uiText(
    when (AvatarCatalog.color(id).id) {
        "violet" -> R.string.avatar_color_violet
        "lime" -> R.string.avatar_color_lime
        "sand" -> R.string.avatar_color_sand
        "sky" -> R.string.avatar_color_sky
        "mint" -> R.string.avatar_color_mint
        "khaki" -> R.string.avatar_color_khaki
        "salmon" -> R.string.avatar_color_salmon
        "steel" -> R.string.avatar_color_steel
        "chartreuse" -> R.string.avatar_color_chartreuse
        "chalk" -> R.string.avatar_color_chalk
        "peach" -> R.string.avatar_color_peach
        "rose" -> R.string.avatar_color_rose
        "leaf" -> R.string.avatar_color_leaf
        "olive" -> R.string.avatar_color_olive
        else -> R.string.avatar_color_amber
    },
)

/** Face name ("grin"; unknown → the fallback face). */
fun avatarFaceName(id: String): UiText = uiText(
    when (AvatarCatalog.face(id)) {
        "cool" -> R.string.avatar_face_cool
        "wink" -> R.string.avatar_face_wink
        "wow" -> R.string.avatar_face_wow
        "grin" -> R.string.avatar_face_grin
        "sleepy" -> R.string.avatar_face_sleepy
        "cheeky" -> R.string.avatar_face_cheeky
        "focus" -> R.string.avatar_face_focus
        "hearts" -> R.string.avatar_face_hearts
        "grumpy" -> R.string.avatar_face_grumpy
        "silly" -> R.string.avatar_face_silly
        "dizzy" -> R.string.avatar_face_dizzy
        else -> R.string.avatar_face_happy
    },
)

/** Pattern picker label: "No pattern", "Stripes pattern". */
fun avatarPatternLabel(id: String): UiText = when (AvatarCatalog.pattern(id)) {
    "stripes" -> uiText(R.string.editor_pattern_option, uiText(R.string.avatar_pattern_stripes))
    "dots" -> uiText(R.string.editor_pattern_option, uiText(R.string.avatar_pattern_dots))
    "zigzag" -> uiText(R.string.editor_pattern_option, uiText(R.string.avatar_pattern_zigzag))
    "grid" -> uiText(R.string.editor_pattern_option, uiText(R.string.avatar_pattern_grid))
    "waves" -> uiText(R.string.editor_pattern_option, uiText(R.string.avatar_pattern_waves))
    else -> uiText(R.string.editor_no_pattern)
}

/** Accessibility text from the kit: "Mia, Sand avatar, grin face" (without [name]: "Sand avatar, grin face"). */
fun avatarDescription(name: String?, avatar: Avatar): UiText {
    val a = avatar.normalized()
    val text = uiText(R.string.avatar_description, avatarColorName(a.color), avatarFaceName(a.face))
    return if (name.isNullOrBlank()) text else uiText(R.string.avatar_description_named, name.trim(), text)
}

/** Game name: "Flip 7", "Skyjo" (names, not translated). */
fun GameKind.title(): UiText = when (this) {
    GameKind.FLIP7 -> uiText(R.string.game_flip7)
    GameKind.SKYJO -> uiText(R.string.game_skyjo)
    GameKind.VENGEANCE -> uiText(R.string.game_vengeance)
}

/** New game segment: "Official", "Always ×2", "Crazy ×2", "Off". */
fun EnderPenalty.label(): UiText = when (this) {
    EnderPenalty.OFFICIAL -> uiText(R.string.ender_official)
    EnderPenalty.ALWAYS -> uiText(R.string.ender_always)
    EnderPenalty.CRAZY -> uiText(R.string.ender_crazy)
    EnderPenalty.OFF -> uiText(R.string.ender_off)
}

/** The penalties in the order New game offers them (Off last). */
val EnderPenaltyChoices: List<EnderPenalty> = listOf(EnderPenalty.OFFICIAL, EnderPenalty.ALWAYS, EnderPenalty.CRAZY, EnderPenalty.OFF)

/** What the [EnderPenalty] does, under the segments. */
fun EnderPenalty.description(): UiText = when (this) {
    EnderPenalty.OFFICIAL -> uiText(R.string.ender_official_description)
    EnderPenalty.ALWAYS -> uiText(R.string.ender_always_description)
    EnderPenalty.CRAZY -> uiText(R.string.ender_crazy_description)
    EnderPenalty.OFF -> uiText(R.string.ender_off_description)
}

/** New game "On a tie" segment: "One more round" (the rule book) / "Shared win". */
fun TieRule.label(): UiText = when (this) {
    TieRule.ONE_MORE_ROUND -> uiText(R.string.tie_one_more_round)
    TieRule.SHARED_WIN -> uiText(R.string.tie_shared_win)
}

/** The tie rules in the order New game offers them (the rule book first). */
val TieRuleChoices: List<TieRule> = listOf(TieRule.ONE_MORE_ROUND, TieRule.SHARED_WIN)

/** What the [TieRule] does, under the segments. */
fun TieRule.description(): UiText = when (this) {
    TieRule.ONE_MORE_ROUND -> uiText(R.string.tie_one_more_round_description)
    TieRule.SHARED_WIN -> uiText(R.string.tie_shared_win_description)
}

/**
 * A round played because of a tie ([GameState.isTieBreak]): "Tie! One more round · Anna and Ben at
 * 212" (the tied players' names from [names], in seating order); `null` in any other round.
 */
fun GameState.tieBreakMessage(names: (Long) -> String): UiText? {
    val tied = tieBreakLeaders
    if (tied.isEmpty()) return null
    val total = totalsThrough(currentRound.number - 1).getValue(tied.first())
    return uiText(R.string.round_tie_message, UiText.Names(tied.map(names)), total)
}

/** Game over headline of a solo game: "200 in 7 rounds", or "Ended after 7 rounds" below the target. */
fun SoloResult.headline(): UiText =
    if (reached) uiPlural(R.plurals.gameover_solo_reached, rounds, target, rounds) else uiPlural(R.plurals.gameover_solo_ended, rounds)

/**
 * The line under it about the best solo result at this target: "New best! Before: 9 rounds",
 * "Ties your best to 200", "Your best to 200: 6 rounds", "Your first solo game to 200"; `null`
 * below the target without any earlier result.
 */
fun SoloResult.bestLine(): UiText? = when {
    reached && previousBest == null -> uiText(R.string.gameover_solo_first, target)
    isNewBest -> uiText(R.string.gameover_solo_new_best, uiPlural(R.plurals.rounds, previousBest!!))
    tiesBest -> uiText(R.string.gameover_solo_tied_best, target)
    previousBest != null -> uiText(R.string.gameover_solo_best, target, uiPlural(R.plurals.rounds, previousBest))
    else -> null
}

/**
 * The Brutal mode rules a game plays, for the running game (round menu): "Brutal mode: Negative
 * points · Minus cards on busts · −15 for others"; `null` without any.
 */
fun BrutalOptions.summary(): UiText? {
    if (!any) return null
    val rules = listOfNotNull(
        uiText(R.string.brutal_short_negative).takeIf { negativePoints },
        uiText(R.string.brutal_short_bust_minus).takeIf { bustMinus },
        uiText(R.string.brutal_short_steal_bonus).takeIf { stealBonus },
    )
    return uiText(R.string.brutal_summary, UiText.Join(rules))
}
