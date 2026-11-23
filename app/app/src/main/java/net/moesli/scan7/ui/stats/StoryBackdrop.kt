package net.moesli.scan7.ui.stats

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import net.moesli.scan7.game.Player
import net.moesli.scan7.stats.StoryCard
import net.moesli.scan7.stats.StoryTone
import net.moesli.scan7.ui.components.colorValue
import net.moesli.scan7.ui.theme.Scan7Theme

/** Strength of the glow at the top; less of it on a bust card, whose big magenta number must stay readable on it. */
internal fun storyGlow(tone: StoryTone): Float = if (tone == StoryTone.BUST) 0.22f else 0.36f

private const val GLOW_END = 0.04f
private const val CARD_ALPHA = 0.07f

/** The strongest backdrop a text can be on ([PaletteContrastTest][net.moesli.scan7.ui.theme]): the glow's top with a tilted card over [ground]. */
internal fun strongestBackdrop(ground: Color, tint: Color, tone: StoryTone): Color =
    tint.copy(alpha = CARD_ALPHA).compositeOver(tint.copy(alpha = storyGlow(tone)).compositeOver(ground))

/** The backdrop's color: the card's player (one or two), magenta on a bust card, else the accent. */
@Composable
internal fun storyTint(card: StoryCard, players: Map<Long, Player>): Color {
    val colors = Scan7Theme.colors
    if (card.tone == StoryTone.BUST) return colors.bust
    val player = card.players.firstOrNull()?.takeIf { card.players.size <= 2 } ?: return colors.accent
    return players[player]?.avatar?.colorValue ?: colors.accent
}

/** A soft glow from the top and two tilted cards in [tint]. */
internal fun DrawScope.storyBackdrop(tint: Color, tone: StoryTone) {
    drawRect(Brush.verticalGradient(listOf(tint.copy(alpha = storyGlow(tone)), tint.copy(alpha = GLOW_END)), endY = size.height * 0.8f))
    val w = size.width * 0.62f
    rotate(-8f) {
        drawRoundRect(tint.copy(alpha = CARD_ALPHA), Offset(size.width * 0.55f, size.height * 0.08f), Size(w, w * 1.4f), CornerRadius(w * 0.1f))
        drawRoundRect(tint.copy(alpha = CARD_ALPHA), Offset(-w * 0.4f, size.height * 0.6f), Size(w, w * 1.4f), CornerRadius(w * 0.1f))
    }
}
