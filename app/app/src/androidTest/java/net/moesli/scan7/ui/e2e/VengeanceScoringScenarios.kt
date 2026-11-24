package net.moesli.scan7.ui.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import net.moesli.scan7.scoring.Card.DIVIDE_2
import net.moesli.scan7.scoring.Card.LUCKY_13
import net.moesli.scan7.scoring.Card.MINUS_10
import net.moesli.scan7.scoring.Card.MINUS_2
import net.moesli.scan7.scoring.Card.MINUS_4
import net.moesli.scan7.scoring.Card.MINUS_6
import net.moesli.scan7.scoring.Card.MINUS_8
import net.moesli.scan7.scoring.Card.N1
import net.moesli.scan7.scoring.Card.N11
import net.moesli.scan7.scoring.Card.N12
import net.moesli.scan7.scoring.Card.N13
import net.moesli.scan7.scoring.Card.N2
import net.moesli.scan7.scoring.Card.N3
import net.moesli.scan7.scoring.Card.N4
import net.moesli.scan7.scoring.Card.N5
import net.moesli.scan7.scoring.Card.N6
import net.moesli.scan7.scoring.Card.N7
import net.moesli.scan7.scoring.Card.N9
import net.moesli.scan7.scoring.Card.THE_ZERO
import net.moesli.scan7.scoring.Card.UNLUCKY_7
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Flip 7: With a Vengeance by its rule book (printed rules, no Brutal mode): numbers add up; ÷2
 * halves the number total (rounded down) before the minus cards; minus cards subtract; the row
 * never goes below 0, and that floor comes before the +15 of a Flip 7; Lucky 13 lets a second 13
 * stand (both count for the Flip 7); Unlucky 7 is a 7; The Zero scores the row 0 unless it is a
 * Flip 7; a duplicate busts (0).
 */
@ReleaseTest
@RunWith(AndroidJUnit4::class)
class VengeanceScoringScenarios : ScenarioTest() {
    private fun start() = newGame(Game.VENGEANCE, "Anna", "Ben")

    @Test
    fun divideByTwo_roundsDown_thenMinusCards() {
        start()
        type("Anna", N13, N11, N9, DIVIDE_2, MINUS_4)
        // (13 + 11 + 9 = 33) ÷ 2 = 16 (rounded down), − 4
        expectTotal("Anna", 12)
    }

    @Test
    fun divideByTwo_oddSingleCard() {
        start()
        type("Anna", N7, DIVIDE_2)
        // 7 ÷ 2 = 3
        expectTotal("Anna", 3)
    }

    @Test
    fun minusCards_floorAtZero() {
        start()
        type("Anna", N5, MINUS_2, MINUS_4)
        // 5 − 2 − 4 = −1 → 0 (printed rules: never below 0)
        expectTotal("Anna", 0)
        expectScored("Anna", 0)
    }

    @Test
    fun allMinusCards_subtractEach() {
        start()
        type("Anna", N13, N12, N11, MINUS_2, MINUS_4, MINUS_6, MINUS_8)
        // 36 − 20
        expectTotal("Anna", 16)
    }

    @Test
    fun flip7_floorComesBeforeTheBonus() {
        start()
        type("Anna", N1, N2, N3, N4, N5, N6, THE_ZERO, DIVIDE_2, MINUS_8, MINUS_10)
        // 21 ÷ 2 = 10, − 18 → floor 0, then + 15 (The Zero in a Flip 7 just adds 0)
        expectTotal("Anna", 15)
    }

    @Test
    fun flip7_bonusNotHalved() {
        start()
        type("Anna", N1, N2, N3, N4, N5, N6, N7, DIVIDE_2)
        // 28 ÷ 2 = 14, + 15
        expectTotal("Anna", 29)
    }

    @Test
    fun lucky13_letsASecond13Stand() {
        start()
        type("Anna", N13, LUCKY_13, N5)
        // 13 + 13 + 5, no bust
        expectTotal("Anna", 31)
        expectScored("Anna", 31)
    }

    @Test
    fun lucky13Pair_countsAsTwoForTheFlip7() {
        start()
        type("Anna", N13, LUCKY_13, N1, N2, N3, N4, N5)
        // 7 cards, six values, but the 13 pair counts twice: Flip 7. 26 + 15 = 41, + 15
        expectTotal("Anna", 56)
    }

    @Test
    fun lucky13_aThird13Busts() {
        start()
        scan("Anna", N13, N13, LUCKY_13)
        expectBust("Anna")
        expectTotal("Anna", 0)
    }

    @Test
    fun two13sWithoutLucky13_bust() {
        start()
        scan("Anna", N13, N13, N4)
        expectBust("Anna")
    }

    @Test
    fun unlucky7_countsAsASeven() {
        start()
        scan("Anna", UNLUCKY_7, N5, expectPoints = 12)
        expectTotal("Anna", 12)
    }

    @Test
    fun unlucky7_andASeven_bust() {
        start()
        scan("Anna", UNLUCKY_7, N7, N2)
        expectBust("Anna")
        expectTotal("Anna", 0)
    }

    @Test
    fun theZero_withoutFlip7_rowScoresZero() {
        start()
        type("Anna", N12, N11, THE_ZERO)
        // "Score zero, unless you Flip 7"
        expectScored("Anna", 0)
        expectTotal("Anna", 0)
    }

    @Test
    fun theZero_withMinusCards_staysZero() {
        start()
        type("Anna", N12, THE_ZERO, MINUS_10)
        expectScored("Anna", 0)
        expectTotal("Anna", 0)
    }

    @Test
    fun theZero_inAFlip7_scoresAsUsual() {
        start()
        type("Anna", THE_ZERO, N1, N2, N3, N4, N5, N6)
        // 21 + 15
        expectTotal("Anna", 36)
    }

    @Test
    fun scan_divideAndMinus_reviewShowsTheSamePoints() {
        start()
        scan("Anna", N12, N9, DIVIDE_2, MINUS_6, expectPoints = 4)
        // 21 ÷ 2 = 10, − 6
        expectTotal("Anna", 4)
    }

    @Test
    fun totalsAddUpOverRounds() {
        start()
        type("Anna", N12, N11)
        type("Ben", N3, MINUS_10)
        closeRound()
        expectRound(2)
        type("Anna", N13, DIVIDE_2)
        type("Ben", N9)
        // Anna 23 + 6, Ben 0 + 9
        expectTotals("Anna" to 29, "Ben" to 9)
    }
}
