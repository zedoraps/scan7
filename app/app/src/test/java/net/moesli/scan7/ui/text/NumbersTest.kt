package net.moesli.scan7.ui.text

import net.moesli.scan7.R
import net.moesli.scan7.game.ResultStatus
import net.moesli.scan7.ui.history.ScoreCell
import net.moesli.scan7.ui.history.text
import net.moesli.scan7.ui.sheet.adjustPreview
import net.moesli.scan7.ui.sheet.formatDelta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Negative numbers are shown with the typographic minus (U+2212) everywhere, never a hyphen. */
class NumbersTest {
    @Test
    fun formatPoints_usesTheMinusSign() {
        assertEquals("46", formatPoints(46))
        assertEquals("0", formatPoints(0))
        assertEquals("−7", formatPoints(-7))
        assertEquals("−" + "2147483648", formatPoints(Int.MIN_VALUE))
    }

    @Test
    fun formatSigned_andDelta() {
        assertEquals("+10", formatSigned(10))
        assertEquals("0", formatSigned(0))
        assertEquals("−12", formatSigned(-12))
        assertEquals(formatSigned(-12), formatDelta(-12))
    }

    @Test
    fun shownTexts_haveNoHyphenMinus() {
        val en = XmlStrings.EN
        val texts = listOf(
            pointsPlural(R.plurals.points, -7).resolve(en),
            pointsPlural(R.plurals.points_with, -7).resolve(en),
            adjustPreview(-3, -5).resolve(en),
            ScoreCell(ResultStatus.SCORED, -7).text().resolve(en),
            ScoreCell(ResultStatus.BUST, -4).text().resolve(en),
            ScoreCell(ResultStatus.OPEN, -15).text().resolve(en),
        )
        assertEquals("−7 points", texts[0])
        assertEquals("Total −3 → −8", texts[2])
        texts.forEach { assertFalse("hyphen in \"$it\"", '-' in it) }
        assertEquals("−7 Punkte", pointsPlural(R.plurals.points, -7).resolve(XmlStrings.DE))
    }
}
