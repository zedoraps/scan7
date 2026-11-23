package net.moesli.scan7.ui.flow

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollTo
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.Locale
import net.moesli.scan7.R
import net.moesli.scan7.ui.components.CONFIRM_ARM_DELAY_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Stats: the Home card, the Stats screen, a player's page, and the Rewind story from Stats and Game over. */
@RunWith(AndroidJUnit4::class)
class StatsFlowTest : FlowTest() {
    /** A finished two-round game: Anna 100, Ben 45 (with a bust), Cleo 60. */
    private fun finishedGame(): Long {
        val (gameId, ids) = seedGame(target = 100)
        io {
            scorePoints(gameId, ids[0], 40)
            scorePoints(gameId, ids[1], 45)
            scorePoints(gameId, ids[2], 30)
            closeRoundAndStartNext(gameId)
            scorePoints(gameId, ids[0], 60)
            bust(gameId, ids[1])
            scorePoints(gameId, ids[2], 30)
            closeRoundAndStartNext(gameId)
        }
        return gameId
    }

    private fun statsCard() = hasContentDescription(str(R.string.stats_title) + ". ", substring = true) and hasClickActionMatcher()

    @Test
    fun homeCard_opensStats_playerPage_andBack() {
        finishedGame()
        launch()
        click(statsCard())
        waitForText(str(R.string.stats_title))
        waitFor(hasContentDescription("${str(R.string.stats_games)}: 1"))
        waitFor(hasContentDescription("${str(R.string.stats_rounds)}: 2"))
        waitFor(hasContentDescription("${str(R.string.stats_busts)}: 1"))

        val row = hasContentDescription(str(R.string.stats_leader_description, "Anna", 1, 1, 100))
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(row)
        click(row)
        waitForText("Anna")
        waitFor(hasContentDescription("${str(R.string.stats_leaderboard)}: ${str(R.string.stats_wins_of, 1, 1)}"))
        waitFor(hasContentDescription(str(R.string.stats_h2h_description, "Ben", 1, 0, 0)))
        Espresso.pressBack()
        waitFor(hasContentDescription("${str(R.string.stats_games)}: 1"))
        click(hasContentDescription(str(R.string.action_back)))
        waitFor(statsCard())
    }

    @Test
    fun noGames_noStatsCard() {
        seedGame()
        launch()
        waitForText(str(R.string.home_resume))
        waitGone(statsCard())
    }

    @Test
    fun rewindFromStats_nextBackAndDone() {
        finishedGame()
        launch()
        click(statsCard())
        click(hasText(str(R.string.stats_rewind_all)))
        toLastCard()
        waitFor(hasContentDescription(str(R.string.stats_record_most_wins), substring = true))
        clickLabel(str(R.string.story_back))
        toLastCard()
        rule.mainClock.advanceTimeBy(CONFIRM_ARM_DELAY_MS + 100)
        clickLabel(str(R.string.story_done))
        waitFor(hasText(str(R.string.stats_rewind_all)))
    }

    /** Game over: the race, the highlights and the game's Rewind (winner last), closed with system back. */
    @Test
    fun gameOver_highlightsAndRewind() {
        val (gameId, ids) = seedGame(target = 100)
        io {
            // Anna is 50 behind Ben after round 2.
            scorePoints(gameId, ids[0], 10)
            scorePoints(gameId, ids[1], 30)
            bust(gameId, ids[2])
            closeRoundAndStartNext(gameId)
            scorePoints(gameId, ids[0], 10)
            scorePoints(gameId, ids[1], 40)
            bust(gameId, ids[2])
            closeRoundAndStartNext(gameId)
            scorePoints(gameId, ids[0], 85)
            bust(gameId, ids[1])
            scorePoints(gameId, ids[2], 10)
        }
        launchRound()
        clickLabel(str(R.string.round_next))
        waitFor(hasContentDescription(str(R.string.gameover_wins, "Anna"), substring = true))
        val comeback = hasContentDescription("${str(R.string.story_kicker_comeback)}, Anna, −50", substring = true)
        waitFor(comeback)
        rule.onNode(comeback).performScrollTo()
        rule.onNode(hasText(str(R.string.gameover_rewind))).performScrollTo()
        click(hasText(str(R.string.gameover_rewind)))
        toLastCard()
        waitFor(hasContentDescription(str(R.string.story_kicker_winner), substring = true))
        Espresso.pressBack()
        waitFor(hasContentDescription(str(R.string.gameover_wins, "Anna"), substring = true))
    }

    /** TalkBack: one live region for all cards (a node replaced with each card would never be announced). */
    @Test
    fun story_isOneLiveRegion_whoseTextFollowsTheCards() {
        finishedGame()
        launch()
        click(statsCard())
        click(hasText(str(R.string.stats_rewind_all)))
        toLastCard()
        val live = SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)
        val last = rule.onNode(live).fetchSemanticsNode()
        val text = last.config[SemanticsProperties.ContentDescription].single()
        assertTrue(text, text.contains(str(R.string.stats_record_most_wins)))
        // Or the story moves on to the last card again while the test waits (no pause with animations off).
        val pause = hasContentDescription(str(R.string.story_pause))
        if (rule.onAllNodes(pause).fetchSemanticsNodes().isNotEmpty()) click(pause)
        clickLabel(str(R.string.story_back))
        rule.waitUntil(TIMEOUT_MS) { rule.onNode(live).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single() != text }
        assertEquals("the same node", last.id, rule.onNode(live).fetchSemanticsNode().id)
    }

    /** Share opens Android's share sheet with the card; the story pauses behind it. */
    @Test
    fun share_startsTheShareSheet() {
        finishedGame()
        launch()
        click(statsCard())
        click(hasText(str(R.string.stats_rewind_all)))
        toLastCard()
        val chooser = InstrumentationRegistry.getInstrumentation().addMonitor(
            IntentFilter(Intent.ACTION_CHOOSER),
            Instrumentation.ActivityResult(Activity.RESULT_OK, null),
            true,
        )
        try {
            click(hasContentDescription(str(R.string.story_share)))
            rule.waitUntil(TIMEOUT_MS) { chooser.hits > 0 }
            val shared = context.cacheDir.resolve("story").listFiles().orEmpty().maxBy { it.lastModified() }
            assertTrue(shared.name, shared.length() > 0)
        } finally {
            InstrumentationRegistry.getInstrumentation().removeMonitor(chooser)
        }
    }

    @Test
    fun german() {
        finishedGame()
        launch(Locale.GERMAN)
        val de = localized(Locale.GERMAN)
        click(hasContentDescription(de.getString(R.string.stats_title) + ". ", substring = true) and hasClickActionMatcher())
        waitFor(hasContentDescription("Raus: 1"))
        waitFor(hasText(de.getString(R.string.stats_rewind_all)))
    }

    /** Next until the last card (cards may also move on by themselves meanwhile). */
    private fun toLastCard() {
        val next = hasText(str(R.string.story_next))
        val done = hasText(str(R.string.story_done))
        rule.waitUntil(TIMEOUT_MS * 4) {
            if (rule.onAllNodes(done).fetchSemanticsNodes().isNotEmpty()) return@waitUntil true
            // Already gone if the story moved on between the two looks.
            runCatching { click(next) }
            false
        }
    }
}
