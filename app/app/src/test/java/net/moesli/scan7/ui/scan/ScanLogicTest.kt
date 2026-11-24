package net.moesli.scan7.ui.scan

import net.moesli.scan7.ui.text.de
import net.moesli.scan7.ui.text.en
import net.moesli.scan7.scoring.Card
import net.moesli.scan7.scoring.Card.BACK
import net.moesli.scan7.scoring.Card.FREEZE
import net.moesli.scan7.scoring.Card.N0
import net.moesli.scan7.scoring.Card.N1
import net.moesli.scan7.scoring.Card.N10
import net.moesli.scan7.scoring.Card.N11
import net.moesli.scan7.scoring.Card.N12
import net.moesli.scan7.scoring.Card.N2
import net.moesli.scan7.scoring.Card.N3
import net.moesli.scan7.scoring.Card.N4
import net.moesli.scan7.scoring.Card.N5
import net.moesli.scan7.scoring.Card.N6
import net.moesli.scan7.scoring.Card.N7
import net.moesli.scan7.scoring.Card.N8
import net.moesli.scan7.scoring.Card.N9
import net.moesli.scan7.scoring.Card.PLUS_2
import net.moesli.scan7.scoring.Card.PLUS_4
import net.moesli.scan7.scoring.Card.PLUS_6
import net.moesli.scan7.scoring.Card.SECOND_CHANCE
import net.moesli.scan7.scoring.Card.TIMES_2
import net.moesli.scan7.scoring.Deck
import net.moesli.scan7.scoring.RowRules
import net.moesli.scan7.scoring.scoreRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanLogicTest {
    @Test
    fun chipLabels() {
        assertEquals(listOf("0", "7", "12", "+4", "+10", "×2", "Freeze", "Flip 3", "2nd chance", "Back"),
            listOf(N0, N7, N12, PLUS_4, Card.PLUS_10, TIMES_2, FREEZE, Card.FLIP_THREE, SECOND_CHANCE, BACK).map { it.chipLabel().en })
        assertEquals("plus 4", PLUS_4.spokenLabel().en)
        assertEquals("times 2", TIMES_2.spokenLabel().en)
        assertEquals("mal 2", TIMES_2.spokenLabel().de)
        // Card names stay as printed in German.
        assertEquals(listOf("Freeze", "Flip 3"), listOf(FREEZE, Card.FLIP_THREE).map { it.chipLabel().de })
    }

    @Test
    fun splitSortsAndSeparatesIgnored() {
        val split = splitCards(listOf(PLUS_4, FREEZE, N12, TIMES_2, N3, BACK, N7))
        assertEquals(listOf(N3, N7, N12, TIMES_2, PLUS_4), split.scoring)
        assertEquals(listOf(FREEZE, BACK), split.ignored)
        assertTrue(splitCards(emptyList()).isEmpty)
    }

    @Test
    fun formula_withoutTimesTwo_numbersThenModifiers() {
        val cards = listOf(N12, N6, PLUS_6, N8, N7, PLUS_4, N11)
        assertEquals("6 + 7 + 8 + 11 + 12\n+ 4 + 6", breakdownText(cards))
        assertEquals(54, scoreRow(cards).total)
    }

    @Test
    fun formula_withTimesTwo_hasParentheses_additionsOnLineTwo() {
        val cards = listOf(N7, N6, TIMES_2, N8, PLUS_4)
        assertEquals("(6 + 7 + 8) × 2\n+ 4", breakdownText(cards))
        assertEquals(46, scoreRow(cards).total)
        assertEquals("7 × 2", breakdownText(listOf(TIMES_2, N7)))
        assertEquals("6 + 7 + 8", breakdownText(listOf(N8, N7, N6)))
    }

    @Test
    fun formula_flip7_addsTheBonusLast() {
        val cards = listOf(N0, N1, N2, N3, N4, N5, N6, PLUS_6, PLUS_2, PLUS_2, SECOND_CHANCE)
        assertEquals("0 + 1 + 2 + 3 + 4 + 5 + 6\n+ 2 + 6 + 15", breakdownText(cards))
        assertEquals(21 + 8 + 15, scoreRow(cards).total)
        val bonus = breakdownFormula(cards).single { it.kind == FormulaKind.BONUS }
        assertEquals("15", bonus.text)
        // TalkBack names the bonus (the screen shows "+ 15 Flip 7").
        assertEquals("0 plus 1 plus 2 plus 3 plus 4 plus 5 plus 6 plus 2 plus 6 plus 15 Flip 7 bonus equals 44", spokenFormula(breakdownFormula(cards)).en)
        assertEquals("0 plus 1 plus 2 plus 3 plus 4 plus 5 plus 6 plus 2 plus 6 plus 15 Flip-7-Bonus gleich 44", spokenFormula(breakdownFormula(cards)).de)
    }

    @Test
    fun formula_secondChance_countsTheDuplicateOnce() {
        assertEquals("5 + 7 + 12", breakdownText(listOf(N5, N7, N7, N12, SECOND_CHANCE)))
    }

    @Test
    fun formula_edgeCases() {
        // No number cards: "0" on line 1, the modifiers on line 2 (×2 doubles nothing).
        assertEquals("0\n+ 4 + 6", breakdownText(listOf(PLUS_6, PLUS_4)))
        assertEquals("0\n+ 4 + 6", breakdownText(listOf(TIMES_2, PLUS_6, PLUS_4)))
        assertEquals("7", breakdownText(listOf(N7)))
        assertEquals("4", breakdownText(listOf(PLUS_4)))
        assertEquals("0", breakdownText(listOf(FREEZE)))
        assertEquals("0", breakdownText(emptyList()))
        // Bust: no formula, the band says it.
        assertTrue(breakdownFormula(listOf(N7, N7, N3)).isEmpty())
    }

    @Test
    fun formula_noEquals_hiddenTotal_andColors() {
        val parts = breakdownFormula(listOf(N7, N6, TIMES_2, N8, PLUS_4))
        assertTrue(parts.none { it.text.contains("=") })
        assertEquals(listOf("6", "7", "8"), parts.filter { it.kind == FormulaKind.NUMBER }.map { it.text })
        assertEquals(listOf("2", "4"), parts.filter { it.kind == FormulaKind.MODIFIER }.map { it.text })
        assertEquals("46", parts.single { it.kind == FormulaKind.TOTAL }.text)
        assertEquals(1, parts.count { it.text == FORMULA_LINE_BREAK })
        assertTrue(parts.filter { it.kind == FormulaKind.OPERATOR }.all { it.text.trim() in setOf("+", "×", "(", ")", "") })
    }

    @Test
    fun formula_spoken() {
        assertEquals(
            "6 plus 7 plus 8 times 2 plus 4 equals 46",
            spokenFormula(breakdownFormula(listOf(N7, N6, TIMES_2, N8, PLUS_4))).en,
        )
        assertEquals("0 plus 4 plus 6 equals 10", spokenFormula(breakdownFormula(listOf(PLUS_6, PLUS_4))).en)
        assertEquals("7", spokenFormula(breakdownFormula(listOf(N7))).en)
        assertEquals("6 plus 7 plus 8 mal 2 plus 4 gleich 46", spokenFormula(breakdownFormula(listOf(N7, N6, TIMES_2, N8, PLUS_4))).de)
    }

    @Test
    fun duplicatesAndSummary() {
        val cards = listOf(N3, N7, N12, N7, N6, TIMES_2)
        val dups = duplicateCounts(cards)
        assertEquals(mapOf(7 to 2), dups)
        assertEquals("Two 7s", duplicateSummary(dups).en)
        assertEquals("Zwei 7er", duplicateSummary(dups).de)
        assertTrue(isDuplicate(N7, dups))
        assertFalse(isDuplicate(N3, dups))
        assertFalse(isDuplicate(TIMES_2, dups))
        assertEquals("Two 3s, three 10s", duplicateSummary(duplicateCounts(listOf(N10, N3, N10, N3, N10))).en)
        assertEquals("", duplicateSummary(duplicateCounts(listOf(N3, PLUS_4, PLUS_4))).en)
    }

    @Test
    fun totalIgnoringBust() {
        val score = scoreRow(listOf(N3, N7, N12, N7, N6, TIMES_2))
        assertTrue(score.bust)
        assertEquals(0, score.total)
        assertEquals(70, score.totalIgnoringBust())
    }

    @Test
    fun reviewVariants() {
        assertEquals(ReviewVariant.Empty, reviewVariant(emptyList()))
        assertEquals(ReviewVariant.Scored, reviewVariant(listOf(FREEZE)))
        assertEquals(ReviewVariant.Scored, reviewVariant(listOf(N7, N8)))
        assertEquals(ReviewVariant.Bust, reviewVariant(listOf(N7, N7)))
    }

    @Test
    fun reviewOutcomes() {
        assertEquals(
            ScanOutcome.Scored(listOf(N8, N9, TIMES_2), listOf(BACK), ScanSource.SCAN),
            reviewOutcome(listOf(TIMES_2, BACK, N9, N8)),
        )
        assertEquals(ScanOutcome.Bust(listOf(N7, N7), listOf(FREEZE)), reviewOutcome(listOf(N7, FREEZE, N7)))
    }

    @Test
    fun toggleAddsOnceAndRemoves() {
        var sel = toggleCard(emptyList(), N11)
        sel = toggleCard(sel, PLUS_4)
        sel = toggleCard(sel, N2)
        assertEquals(listOf(N2, N11, PLUS_4), sel)
        sel = toggleCard(sel, N11)
        assertEquals(listOf(N2, PLUS_4), sel)
        // Toggling a duplicated (prefilled) number removes one copy at a time.
        assertEquals(listOf(N3, N7), toggleCard(listOf(N3, N7, N7), N7))
    }

    @Test
    fun toggle_multisetDecrementsAndAddsBack() {
        var sel = manualStart(listOf(N3, N12, N12, PLUS_4)).scoring // Fix after a bust scan
        assertEquals(2, selectedCount(sel, N12))
        assertTrue(scoreRow(sel).bust)
        assertEquals("2 selected, tap to remove one", gridCountState(selectedCount(sel, N12))!!.en)
        sel = toggleCard(sel, N12) // 2 → 1: no longer bust
        assertEquals(listOf(N3, N12, PLUS_4), sel)
        assertFalse(scoreRow(sel).bust)
        assertEquals(19, scoreRow(sel).total)
        assertEquals(null, gridCountState(1))
        sel = toggleCard(sel, N12) // 1 → 0
        assertEquals(0, selectedCount(sel, N12))
        sel = toggleCard(sel, N12) // 0 → 1: the grid adds one copy only
        assertEquals(1, selectedCount(sel, N12))
        assertEquals(sel, toggleCard(sel, N12).let { toggleCard(it, N12) })
        assertEquals(ScanOutcome.Scored(listOf(N3, N12, PLUS_4), emptyList(), ScanSource.MANUAL), manualOutcome(sel, emptyList()))
    }

    @Test
    fun secondChance_reviewAndManual() {
        val row = detected(N5, N10, N7, N7, N12, FREEZE, SECOND_CHANCE)
        assertEquals(ReviewVariant.Scored, reviewVariant(row, emptySet()))
        assertTrue(reviewChips(row, emptySet()).none { it.look == ChipLook.Duplicate })
        val outcome = reviewOutcome(row, emptySet()) as ScanOutcome.Scored
        assertEquals(34, outcome.score.total)
        assertEquals("5 + 7 + 10 + 12", breakdownText(includedCards(row, emptySet())))
        // Left-out Second Chance → bust again.
        assertEquals(ReviewVariant.Bust, reviewVariant(row, setOf(6)))
        assertTrue(reviewOutcome(row, setOf(6)) is ScanOutcome.Bust)
        // Fix: the Second Chance is an ignored chip but still counts.
        val start = manualStart(includedCards(row, emptySet()))
        assertEquals(listOf(FREEZE, SECOND_CHANCE), start.ignored)
        assertTrue(manualOutcome(start.scoring, start.ignored) is ScanOutcome.Scored)
        assertTrue(manualOutcome(start.scoring, listOf(FREEZE)) is ScanOutcome.Bust)
    }

    @Test
    fun secondChance_cancelledCopyFreesNumberSlot() {
        val sel = listOf(N1, N2, N3, N4, N5, N6, N6)
        assertFalse(isGridCardEnabled(sel, N9))
        assertTrue(isGridCardEnabled(sel, N9, listOf(SECOND_CHANCE)))
        assertEquals(sel + N9, toggleCard(sel, N9, listOf(SECOND_CHANCE)))
        assertFalse(overNumberLimit(sel + N9 + SECOND_CHANCE))
    }

    @Test
    fun chipRemoval_singleCopyEndsBust() {
        val sel = listOf(N3, N12, N12)
        val after = removeChipAt(sel, 1)
        assertEquals(listOf(N3, N12), after)
        assertTrue(duplicateCounts(sel).isNotEmpty())
        assertTrue(duplicateCounts(after).isEmpty())
        assertTrue(manualOutcome(sel, emptyList()) is ScanOutcome.Bust)
        assertTrue(manualOutcome(after, emptyList()) is ScanOutcome.Scored)
    }

    @Test
    fun removeChipRemovesOnlyThatCopy() {
        assertEquals(listOf(N3, N7), removeChipAt(listOf(N3, N7, N7), 2))
    }

    @Test
    fun manualStartCollapsesModifiersKeepsDuplicateNumbers() {
        val start = manualStart(listOf(PLUS_4, N7, FREEZE, N7, PLUS_4, TIMES_2, TIMES_2))
        assertEquals(listOf(N7, N7, TIMES_2, PLUS_4), start.scoring)
        assertEquals(listOf(FREEZE), start.ignored)
    }

    @Test
    fun manualGrid() {
        assertEquals(13, ManualNumbers.size)
        assertEquals(listOf("+2", "+4", "+6", "+8", "+10", "×2"), ManualModifiers.map { it.chipLabel().en })
    }

    @Test
    fun manualOutcomes() {
        assertEquals(
            ScanOutcome.Scored(listOf(N2, PLUS_4), listOf(FREEZE), ScanSource.MANUAL),
            manualOutcome(listOf(PLUS_4, N2), listOf(FREEZE)),
        )
        assertEquals(ScanOutcome.Bust(listOf(N7, N7), emptyList(), ScanSource.MANUAL), manualOutcome(listOf(N7, N7), emptyList()))
        assertEquals(ScanOutcome.Scored(emptyList(), emptyList(), ScanSource.MANUAL), manualOutcome(emptyList(), emptyList()))
    }

    // ---- Leaving cards out on the review ----

    private fun detected(vararg cards: Card) = cards.mapIndexed { i, c -> DetectedCard(i, c) }

    @Test
    fun toggleExcluded_addsAndRemoves() {
        val once = toggleExcluded(emptySet(), 2)
        assertEquals(setOf(2), once)
        assertEquals(emptySet<Int>(), toggleExcluded(once, 2))
    }

    @Test
    fun excludingNeighboursSeven_noBust() {
        val cards = detected(N7, N5, N7, PLUS_4)
        assertEquals(ReviewVariant.Bust, reviewVariant(cards, emptySet()))
        assertEquals(ReviewVariant.Scored, reviewVariant(cards, setOf(2)))
        val outcome = reviewOutcome(cards, setOf(2))
        assertEquals(ScanOutcome.Scored(listOf(N5, N7, PLUS_4), emptyList(), ScanSource.SCAN, excluded = setOf(2)), outcome)
        assertEquals(16, (outcome as ScanOutcome.Scored).score.total)
    }

    @Test
    fun excludedCards_notInScoreOrCards() {
        val cards = detected(N12, TIMES_2, FREEZE, N3)
        assertEquals(listOf(N12, FREEZE, N3), includedCards(cards, setOf(1)))
        val outcome = reviewOutcome(cards, setOf(1, 2)) as ScanOutcome.Scored
        assertEquals(listOf(N3, N12), outcome.cards)
        assertEquals(emptyList<Card>(), outcome.ignored)
        assertEquals(15, outcome.score.total)
        assertEquals(setOf(1, 2), outcome.excluded)
    }

    @Test
    fun allExcluded_scoredZeroNotEmpty() {
        val cards = detected(N7)
        assertEquals(ReviewVariant.Scored, reviewVariant(cards, setOf(0)))
        assertEquals(ReviewVariant.Empty, reviewVariant(emptyList(), emptySet()))
        assertEquals(0, (reviewOutcome(cards, setOf(0)) as ScanOutcome.Scored).score.total)
    }

    @Test
    fun reviewChips_looksAndOrder() {
        val chips = reviewChips(detected(FREEZE, N7, N7, N2), setOf(2))
        assertEquals(listOf(N2, N7, N7, FREEZE), chips.map { it.card })
        assertEquals(listOf(ChipLook.Normal, ChipLook.Normal, ChipLook.Excluded, ChipLook.Ignored), chips.map { it.look })
        val bust = reviewChips(detected(N7, N7), emptySet())
        assertEquals(listOf(ChipLook.Duplicate, ChipLook.Duplicate), bust.map { it.look })
    }

    @Test
    fun withExcluded_keepsCards() {
        val manual = manualOutcome(listOf(N2), emptyList()).withExcluded(setOf(4))
        assertEquals(ScanOutcome.Scored(listOf(N2), emptyList(), ScanSource.MANUAL, excluded = setOf(4)), manual)
    }

    @Test
    fun pickBox_smallestContainingWins() {
        val big = HitBox(0, 0f, 0f, 300f, 400f)
        val small = HitBox(1, 100f, 100f, 200f, 250f)
        assertEquals(1, pickBox(listOf(big, small), 150f, 150f, minSize = 48f))
        assertEquals(0, pickBox(listOf(big, small), 20f, 20f, minSize = 48f))
        assertEquals(null, pickBox(listOf(big, small), 500f, 500f, minSize = 48f))
    }

    // ---- At most 7 number cards ----

    private val sevenNumbers = listOf(N1, N2, N3, N4, N5, N6, N7)

    @Test
    fun numberLimit_sevenAllowed_eighthBlocked() {
        var sel = emptyList<Card>()
        sevenNumbers.forEach { sel = toggleCard(sel, it) }
        assertEquals(sevenNumbers, sel)
        assertFalse(canAddNumber(sel))
        assertFalse(overNumberLimit(sel))
        assertEquals(sel, toggleCard(sel, N8)) // the 8th is not added
        assertFalse(isGridCardEnabled(sel, N8))
        assertTrue(isGridCardEnabled(sel, N3)) // selected: still removable
        assertEquals("7 number cards – the maximum", numberLimitHint(sel)!!.en)
        // Deselecting re-enables the others.
        val six = toggleCard(sel, N3)
        assertTrue(canAddNumber(six))
        assertTrue(isGridCardEnabled(six, N8))
        assertEquals(null, numberLimitHint(six))
        assertEquals(listOf(N1, N2, N4, N5, N6, N7, N8), toggleCard(six, N8))
    }

    @Test
    fun numberLimit_duplicatesCount() {
        val bustAtSeven = listOf(N1, N2, N3, N4, N5, N7, N7) // 6 different + 1 duplicate
        assertEquals(7, numberCardCount(bustAtSeven))
        assertFalse(canAddNumber(bustAtSeven))
        assertEquals(bustAtSeven, toggleCard(bustAtSeven, N9))
        assertTrue(overNumberLimit(bustAtSeven + N9))
        assertEquals("8 number cards – at most 7 fit in a row", numberLimitHint(bustAtSeven + N9)!!.en)
    }

    @Test
    fun numberLimit_modifiersUnaffected() {
        var sel = sevenNumbers
        ManualModifiers.forEach {
            assertTrue(isGridCardEnabled(sel, it))
            sel = toggleCard(sel, it)
        }
        assertEquals(7 + ManualModifiers.size, sel.size)
        assertEquals(7, numberCardCount(sel + FREEZE + BACK))
        assertFalse(overNumberLimit(sel + FREEZE + BACK))
    }

    @Test
    fun numberLimit_review_excludedDontCount() {
        val cards = detected(N1, N2, N3, N4, N5, N6, N7, N8, PLUS_4, FREEZE)
        assertTrue(reviewOverNumberLimit(cards, emptySet()))
        assertFalse(reviewOverNumberLimit(cards, setOf(7)))
        assertFalse(reviewOverNumberLimit(cards, setOf(0, 7)))
        assertTrue(reviewOverNumberLimit(cards, setOf(8, 9))) // leaving out non-numbers doesn't help
        assertFalse(reviewOverNumberLimit(detected(N1, N2, N3, N4, N5, N6, N7, PLUS_4, TIMES_2), emptySet()))
    }

    @Test
    fun pickBox_inflatesSmallBoxes() {
        val tiny = HitBox(3, 100f, 100f, 110f, 110f) // 10 × 10 → 48 × 48 around its center
        assertEquals(3, pickBox(listOf(tiny), 125f, 125f, minSize = 48f))
        assertEquals(null, pickBox(listOf(tiny), 131f, 105f, minSize = 48f))
    }

    // ---- Flip 7: With a Vengeance -----------------------------------------------------------------

    @Test
    fun vengeance_chipAndSpokenLabels() {
        assertEquals(
            listOf("13", "13★", "7", "0", "÷2", "−6", "Just One More", "Flip Four"),
            listOf(Card.N13, Card.LUCKY_13, Card.UNLUCKY_7, Card.THE_ZERO, Card.DIVIDE_2, Card.MINUS_6, Card.JUST_ONE_MORE, Card.FLIP_FOUR)
                .map { it.chipLabel().en },
        )
        assertEquals("minus 6", Card.MINUS_6.spokenLabel().en)
        assertEquals("geteilt durch 2", Card.DIVIDE_2.spokenLabel().de)
        assertEquals("Lucky 13", Card.LUCKY_13.spokenLabel().de)
        assertEquals("The Zero", Card.THE_ZERO.spokenLabel().en)
    }

    @Test
    fun vengeance_sortAndSplit() {
        val split = splitCards(listOf(Card.MINUS_2, Card.STEAL, Card.LUCKY_13, N3, Card.DIVIDE_2, Card.N13, Card.MINUS_10, Card.THE_ZERO))
        assertEquals(listOf(Card.THE_ZERO, N3, Card.N13, Card.LUCKY_13, Card.DIVIDE_2, Card.MINUS_2, Card.MINUS_10), split.scoring)
        assertEquals(listOf(Card.STEAL), split.ignored)
    }

    @Test
    fun vengeance_formula() {
        assertEquals("(8 + 11 + 13) ÷ 2\n− 6", breakdownText(listOf(Card.N13, N11, N8, Card.DIVIDE_2, Card.MINUS_6)))
        assertEquals("5 ÷ 2", breakdownText(listOf(N5, Card.DIVIDE_2)))
        assertEquals("12\n− 2 − 10", breakdownText(listOf(N12, Card.MINUS_10, Card.MINUS_2)))
        assertEquals("0\n− 4 → 0", breakdownText(listOf(Card.MINUS_4)))
        assertEquals("5 + 13 + 13", breakdownText(listOf(Card.LUCKY_13, N5, Card.N13)))
        // The Zero: the number cards, then "The Zero → 0" without a Flip 7; the usual formula with one.
        val zeroed = breakdownFormula(listOf(Card.THE_ZERO, N12, N11, Card.DIVIDE_2, Card.MINUS_2))
        assertEquals("0 + 11 + 12\n0", breakdownText(listOf(Card.THE_ZERO, N12, N11, Card.DIVIDE_2, Card.MINUS_2)))
        assertEquals(FormulaKind.ZERO, zeroed.dropLast(1).last().kind)
        assertEquals("0 plus 11 plus 12 The Zero makes it 0 equals 0", spokenFormula(zeroed).en)
        assertEquals("0 plus 11 plus 12 Null macht 0 daraus gleich 0", spokenFormula(zeroed).de)
        assertEquals("0 + 1 + 2 + 3 + 4 + 5 + 6\n− 2 + 15", breakdownText(listOf(Card.THE_ZERO, N1, N2, N3, N4, N5, N6, Card.MINUS_2)))
        assertEquals(
            "8 plus 11 plus 13 divided by 2 minus 6 equals 10",
            spokenFormula(breakdownFormula(listOf(Card.N13, N11, N8, Card.DIVIDE_2, Card.MINUS_6))).en,
        )
    }

    @Test
    fun vengeance_formula_floorBeforeTheBonus() {
        // Below zero: "→ 0", and the hidden total is the floor.
        assertEquals("3\n− 10 → 0", breakdownText(listOf(N3, Card.MINUS_10)))
        assertEquals("0", breakdownFormula(listOf(N3, Card.MINUS_10)).last().text)
        assertEquals("3 minus 10 becomes 0 equals 0", spokenFormula(breakdownFormula(listOf(N3, Card.MINUS_10))).en)
        // 1..6 + 13 = 34, ÷ 2 = 17, − 18 → 0, + 15 Flip 7 = 15.
        val seven = listOf(N1, N2, N3, N4, N5, N6, Card.N13, Card.DIVIDE_2, Card.MINUS_10, Card.MINUS_8)
        assertEquals("(1 + 2 + 3 + 4 + 5 + 6 + 13) ÷ 2\n− 8 − 10 → 0 + 15", breakdownText(seven))
        assertEquals("15", breakdownFormula(seven).last().text)
        assertEquals(FormulaKind.BONUS, breakdownFormula(seven).dropLast(1).last().kind)
        // Exactly 0 is no floor.
        assertEquals("10\n− 10", breakdownText(listOf(N10, Card.MINUS_10)))
    }

    @Test
    fun brutal_formula_withoutTheFloor() {
        val noFloor = RowRules(floorAtZero = false)
        // No "→ 0": the total is negative.
        assertEquals("3\n− 10", breakdownText(listOf(N3, Card.MINUS_10), noFloor))
        assertEquals("−7", breakdownFormula(listOf(N3, Card.MINUS_10), noFloor).last().text)
        assertEquals("3 minus 10 equals −7", spokenFormula(breakdownFormula(listOf(N3, Card.MINUS_10), noFloor)).en)
        assertEquals("0\n− 4", breakdownText(listOf(Card.MINUS_4), noFloor))
        // The bonus adds to the negative row: −1 + 15 = 14.
        val seven = listOf(N1, N2, N3, N4, N5, N6, Card.N13, Card.DIVIDE_2, Card.MINUS_10, Card.MINUS_8)
        assertEquals("(1 + 2 + 3 + 4 + 5 + 6 + 13) ÷ 2\n− 8 − 10 + 15", breakdownText(seven, noFloor))
        assertEquals("14", breakdownFormula(seven, noFloor).last().text)
        // The bust panel's struck-through total has no floor either.
        assertEquals(-7, scoreRow(listOf(N3, Card.MINUS_10)).totalIgnoringBust(noFloor))
        assertEquals(0, scoreRow(listOf(N3, Card.MINUS_10)).totalIgnoringBust())
    }

    @Test
    fun vengeance_duplicatesAndLimit() {
        assertEquals(emptyMap<Int, Int>(), duplicateCounts(listOf(Card.LUCKY_13, Card.N13)))
        assertEquals(mapOf(13 to 2), duplicateCounts(listOf(Card.N13, Card.N13)))
        assertEquals(mapOf(13 to 3), duplicateCounts(listOf(Card.LUCKY_13, Card.N13, Card.N13)))
        assertEquals(ReviewVariant.Scored, reviewVariant(listOf(Card.LUCKY_13, Card.N13)))
        assertEquals(ReviewVariant.Bust, reviewVariant(listOf(Card.UNLUCKY_7, N7)))
        // 13, Lucky 13 and five more numbers: a Flip 7 with seven number cards, the limit.
        val seven = listOf(N1, N2, N3, N4, N5, Card.N13, Card.LUCKY_13)
        assertFalse(canAddNumber(seven))
        assertEquals(56, scoreRow(seven).totalIgnoringBust())
    }

    @Test
    fun vengeance_manualGrid() {
        assertEquals(
            listOf("0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "13★"),
            manualNumbers(Deck.VENGEANCE).map { it.chipLabel().en },
        )
        assertEquals(Card.THE_ZERO, manualNumbers(Deck.VENGEANCE).first())
        assertEquals(listOf("÷2", "−2", "−4", "−6", "−8", "−10"), manualModifiers(Deck.VENGEANCE).map { it.chipLabel().en })
        assertEquals(ManualNumbers, manualNumbers(Deck.FLIP7))
        // A scanned Unlucky 7 becomes the grid's 7.
        assertEquals(listOf(N7), manualStart(listOf(Card.UNLUCKY_7)).scoring)
        val outcome = manualOutcome(listOf(Card.N13, Card.LUCKY_13, Card.DIVIDE_2), emptyList())
        assertTrue(outcome is ScanOutcome.Scored)
        assertEquals(13, (outcome as ScanOutcome.Scored).score.total)
    }

    // ---- Scan ⇄ Type ---------------------------------------------------------------------------

    @Test
    fun freshEntry_thatStartsByTyping_comesBackToTheEntry() {
        val e = FreshEntry(EntryWay.TYPED, canScan = true)
        assertEquals(EntryWay.TYPED, e.back(EntryWay.CAMERA))
        assertEquals(null, e.back(EntryWay.TYPED)) // leaves: no camera below the entry
        assertEquals(EntryWay.TYPED, e.afterDenied)
        assertFalse(e.backDiscardsTyped)
    }

    @Test
    fun freshEntry_thatStartsOnTheCamera_comesBackToTheCamera() {
        val e = FreshEntry(EntryWay.CAMERA, canScan = true)
        assertEquals(EntryWay.CAMERA, e.back(EntryWay.TYPED))
        assertEquals(null, e.back(EntryWay.CAMERA))
        assertEquals(null, e.afterDenied) // the camera's own panel (Allow / Settings)
        assertTrue(e.backDiscardsTyped)
    }
}
