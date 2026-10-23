package net.moesli.scan7.ui.scan

import net.moesli.scan7.detection.Box
import net.moesli.scan7.detection.Detection
import net.moesli.scan7.scoring.Card
import net.moesli.scan7.skyjo.SkyjoCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkyjoScanLogicTest {
    private fun det(vararg labels: String) = labels.mapIndexed { i, l -> Detection(l, 0.9f, Box(i * 0.1f, 0f, i * 0.1f + 0.08f, 0.12f)) }

    @Test
    fun detected_valuesAndBacks_unknownLabelsSkipped() {
        val d = skyjoDetected(det("12", "back", "-2", "07", "0"))
        // "07" is a Flip 7 label, not a Skyjo one.
        assertEquals(listOf(0, 1, 2, 4), d.map { it.index })
        assertEquals(listOf(SkyjoCard.N12, null, SkyjoCard.M2, SkyjoCard.N0), d.map { it.card })
    }

    @Test
    fun included_leavesOutExcludedAndBacks() {
        val d = skyjoDetected(det("5", "back", "-1", "9"))
        assertEquals(listOf(SkyjoCard.N5, SkyjoCard.M1, SkyjoCard.N9), skyjoIncluded(d, emptySet()))
        assertEquals(listOf(SkyjoCard.N5, SkyjoCard.N9), skyjoIncluded(d, setOf(2)))
        assertEquals(1, skyjoFaceDown(d, emptySet()))
        assertEquals(0, skyjoFaceDown(d, setOf(1)))
    }

    @Test
    fun overLimit_moreThanTwelveFaceUpCards() {
        val thirteen = skyjoDetected(det(*Array(13) { "3" }))
        assertTrue(skyjoOverLimit(thirteen, emptySet()))
        assertFalse(skyjoOverLimit(thirteen, setOf(0)))
        // Backs don't count towards the 12.
        assertFalse(skyjoOverLimit(skyjoDetected(det(*Array(12) { "3" }, "back")), emptySet()))
    }

    @Test
    fun chips_sortedByValue_backsLast_excludedStayInPlace() {
        val d = skyjoDetected(det("10", "back", "-2", "4", "4"))
        val chips = skyjoChips(d, setOf(3))
        assertEquals(listOf(SkyjoCard.M2, SkyjoCard.N4, SkyjoCard.N4, SkyjoCard.N10, null), chips.map { it.card })
        assertEquals(listOf(2, 3, 4, 0, 1), chips.map { it.index })
        assertEquals(listOf(false, true, false, false, false), chips.map { it.excluded })
        assertNull(chips.last().card)
    }

    @Test
    fun trainingOutcome_countsBacksAsIgnored_excludedLabels() {
        val detections = det("8", "back", "11", "2")
        val d = skyjoDetected(detections)
        val excluded = setOf(2)
        val cards = skyjoIncluded(d, excluded)
        val o = skyjoTrainingOutcome(cards, d, excluded, detections.map { it.label }, fromScan = true)
        assertEquals("scored", o.kind)
        assertEquals("scan", o.source)
        assertEquals(listOf("8", "2"), o.cards)
        assertEquals(listOf(Card.BACK.label), o.ignored)
        assertEquals(10, o.points)
        assertEquals(listOf("11"), o.excluded)
        assertEquals("manual_after_scan", skyjoTrainingOutcome(cards, d, excluded, detections.map { it.label }, fromScan = false).source)
    }

    @Test
    fun boxes_skyjoLabels_backIgnored() {
        val boxes = scanBoxes(det("12", "back", "07"), markDuplicates = false, excluded = setOf(0), cardOf = SkyjoLabels)
        assertEquals(listOf(SkyjoCard.N12, Card.BACK), boxes.map { it.card })
        assertEquals(listOf(BoxLook.Excluded, BoxLook.Ignored), boxes.map { it.look })
        assertEquals(BoxLook.Scoring, scanBoxes(det("-1"), markDuplicates = true, cardOf = SkyjoLabels).single().look)
    }
}
