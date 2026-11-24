package net.moesli.scan7.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** One text size per row of labels, breaks between words, stacking when tight. */
class LabelFitTest {
    /** 10 px per character at full size. */
    private val width = { text: String -> text.length * 10f }

    @Test
    fun roomyRow_fullSize_oneLine() {
        val fit = fitButtonRow(listOf(ButtonLabelSpec("Players", 100f), ButtonLabelSpec("New game", 200f)), width)
        assertEquals(1f, fit.scale)
        assertEquals(listOf("Players", "New game"), fit.texts)
    }

    /** Home without Solo and Join (a Scanjo build without a radio). */
    @Test
    fun noButtons_noCrash() {
        assertEquals(ButtonRowFit(1f, emptyList()), fitButtonRow(emptyList(), width))
    }

    @Test
    fun theTightestLabelSetsTheSizeOfTheRow() {
        val fit = fitButtonRow(listOf(ButtonLabelSpec("Players", 70f), ButtonLabelSpec("Solo", 200f)), width)
        assertEquals(1f, fit.scale)
        val tight = fitButtonRow(listOf(ButtonLabelSpec("Players", 63f), ButtonLabelSpec("Solo", 200f)), width)
        assertEquals(0.9f, tight.scale, 0.001f)
        assertEquals(listOf("Players", "Solo"), tight.texts)
    }

    @Test
    fun breaksBetweenWords_neverInsideOne() {
        // "Solo challenge" (140) in 80: one line would be 0.57, two lines ("challenge" = 90) 0.89.
        val fit = fitButtonRow(listOf(ButtonLabelSpec("Solo challenge", 80f), ButtonLabelSpec("Join", 80f)), width)
        assertEquals(80f / 90f, fit.scale, 0.001f)
        assertEquals(listOf("Solo\nchallenge", "Join"), fit.texts)
        // A single word can only shrink.
        val word = fitButtonRow(listOf(ButtonLabelSpec("Gegenuhrzeigersinn", 90f)), width)
        assertEquals(0.5f, word.scale, 0.001f)
        assertEquals(listOf("Gegenuhrzeigersinn"), word.texts)
    }

    @Test
    fun theBadgeShrinksWithTheLabel() {
        // "Join a game" (110) + BETA (50) in 120 → 0.75 on one line; two lines ("Join" / "a game" = 60) + 50 → 1.
        val fit = fitButtonRow(listOf(ButtonLabelSpec("Join a game", 120f, extra = 50f)), width)
        assertEquals(1f, fit.scale)
        assertEquals(listOf("Join\na game"), fit.texts)
    }

    @Test
    fun stacksWhenTheHalvesGetTooSmall() {
        assertTrue(shouldStack(ButtonRowFit(0.5f, emptyList())))
        assertFalse(shouldStack(ButtonRowFit(0.85f, emptyList())))
    }

    @Test
    fun ownBreaksAndNoBreakMode() {
        // "Gegen-\nuhrzeigersinn" keeps its own lines; fitOneLine tabs never break.
        val own = fitButtonRow(listOf(ButtonLabelSpec("Gegen-\nuhr", 60f)), { t -> t.lines().maxOf { it.length } * 10f })
        assertEquals(1f, own.scale)
        assertEquals(listOf("Gegen-\nuhr"), own.texts)
        val oneLine = fitButtonRow(listOf(ButtonLabelSpec("Solo challenge", 70f)), width, allowBreak = false)
        assertEquals(0.5f, oneLine.scale, 0.001f)
        assertEquals(listOf("Solo challenge"), oneLine.texts)
    }
}
