package net.moesli.scan7.ui.scan

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.moesli.scan7.game.Avatar
import net.moesli.scan7.scoring.Card
import net.moesli.scan7.skyjo.SkyjoCard
import net.moesli.scan7.ui.components.PlayerUi
import net.moesli.scan7.ui.theme.Scan7Theme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 360×640 dp at font scale 2.0 in German: a whole row of entered cards and a full-height Save stay visible. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "de-w360dp-h640dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text heights: they are what squeezes the chips
class EntryDenseUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val anna = PlayerUi("Anna-Katharina", Avatar("happy", "dots", "violet"), total = 88, id = "1")

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) { Scan7Theme { content() } }
    }

    private fun SemanticsNodeInteraction.assertWhole(minHeight: Int) {
        val shown = getBoundsInRoot().height
        val all = getUnclippedBoundsInRoot().height
        assertTrue("$shown of $all shown", shown >= all - 0.5.dp && shown >= minHeight.dp)
    }

    /** The chip with [label] in the scrolling card area. */
    private fun chip(label: String) = compose.onNode(hasText(label) and hasClickAction() and hasAnyAncestor(hasScrollAction()))

    @Test
    fun flip7() {
        show { ManualEntryStep(anna, SplitCards(listOf(Card.N3, Card.N12), emptyList()), {}, {}, onScan = {}) }
        compose.onNode(hasContentDescription("3") and hasAnyAncestor(hasScrollAction())).assertWhole(40)
        compose.onNodeWithText("Speichern").assertWhole(64)
    }

    @Test
    fun skyjo() {
        show { SkyjoEntryStep(anna, listOf(12, 4).map(SkyjoCard::of), {}, {}, {}, onScan = {}) }
        chip("4").assertWhole(44)
        compose.onNodeWithText("Speichern").assertWhole(64)
    }
}
