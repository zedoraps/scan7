package net.moesli.scan7.ui.e2e

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import net.moesli.scan7.R
import net.moesli.scan7.scoring.Card.N1
import net.moesli.scan7.scoring.Card.N10
import net.moesli.scan7.scoring.Card.N12
import net.moesli.scan7.scoring.Card.N3
import net.moesli.scan7.scoring.Card.N7
import net.moesli.scan7.scoring.Card.N8
import net.moesli.scan7.scoring.Card.N9
import net.moesli.scan7.ui.flow.TIMEOUT_MS
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The target (New game TARGET, round menu "Target points"): default 200 (Skyjo 100); changing it
 * mid-game decides the next round close; lowering it to or below the leader asks first.
 */
@ReleaseTest
@RunWith(AndroidJUnit4::class)
class TargetScenarios : ScenarioTest() {
    private fun targetIs(target: Int) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, pts(target))

    @Test
    fun newGame_defaultTargets_200_skyjo100_switchingResets() {
        ensurePlayers(listOf("Anna", "Ben"))
        io { setSkyjoPreview(true) }
        startApp()
        clickLabel(str(R.string.action_new_game))
        pickPlayers(listOf("Anna", "Ben"))
        clickLabel(str(R.string.action_next))
        waitFor(hasContentDescription(str(R.string.newgame_target_description)) and targetIs(200))
        tap(hasContentDescription(gameTitle(Game.SKYJO)))
        waitFor(hasContentDescription(str(R.string.newgame_target_description)) and targetIs(100))
        setTarget(150, R.string.newgame_target_description)
        tap(hasContentDescription(gameTitle(Game.FLIP7)))
        waitFor(hasContentDescription(str(R.string.newgame_target_description)) and targetIs(200))
    }

    @Test
    fun lowerTheTargetBelowTheLeader_asksFirst_thenTheGameEndsAfterTheRound() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N12, N10)
        menuTarget(100, confirmLower = null)
        // 22 < 100: no question.
        rule.waitUntil(TIMEOUT_MS) { state().target == 100 }
        type("Ben", N3)
        closeRound()
        expectRound(2)
        type("Anna", N12, N10, N9, N8, N7)
        // Anna 22 + 46 = 68 (< 100): lowering to 60 (below the leader) asks first.
        menuTarget(60, confirmLower = true)
        rule.waitUntil(TIMEOUT_MS) { state().target == 60 }
        expectGameGoesOn(2)
        type("Ben", N1)
        closeRound()
        expectGameOver("Anna", points = 68)
    }

    @Test
    fun lowerTheTargetBelowTheLeader_cancel_keepsTheTarget() {
        seed(Game.FLIP7, "Anna", "Ben", open = false)
        seedRounds(mapOf("Anna" to 120, "Ben" to 30))
        resumeFromHome()
        menuTarget(100, confirmLower = false)
        assertEquals(200, state().target)
        expectProgress(0, 2, 200)
    }

    @Test
    fun raiseTheTargetMidGame_thePlayGoesOnPastTheOldOne() {
        seed(Game.FLIP7, "Anna", "Ben", open = false)
        seedRounds(mapOf("Anna" to 190, "Ben" to 30))
        resumeFromHome()
        menuTarget(300)
        type("Anna", N12)
        type("Ben", N1)
        closeRound()
        // 202 < 300
        expectGameGoesOn(3)
        expectProgress(0, 2, 300)
    }

    @Test
    fun targetChange_isShownInTheProgressAndHome() {
        newGame(Game.FLIP7, "Anna", "Ben")
        menuTarget(250)
        expectProgress(0, 2, 250)
        assertEquals(250, io { activeGame.first() }!!.state.target)
    }

    @Test
    fun newGameTarget_isUsedForTheEnd() {
        newGame(Game.FLIP7, "Anna", "Ben", target = 50)
        type("Anna", N12, N10, N3)
        type("Ben", N1)
        closeRound()
        expectGameGoesOn(2)
        type("Anna", N12, N10, N3)
        type("Ben", N1)
        closeRound()
        // 50 = target: over.
        expectGameOver("Anna", points = 50)
    }
}
