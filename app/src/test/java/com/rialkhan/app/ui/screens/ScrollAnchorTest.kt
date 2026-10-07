package com.rialkhan.app.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * T-26 — the two scroll-anchor rules, pinned by value.
 *
 * The register's fix used to live only inside the manual-converter composable, so a test could read it
 * but never run it. These cases execute the arithmetic that was lifted into [scrollAnchorShift] and
 * [anchoredScrollOffset], and they pin the two things the row is really about: a measurement with no
 * earlier one to compare against must contribute nothing, and the offset must not be nudged while the
 * user is still at the top. Plain JVM only — no Android, no Robolectric, because this host cannot
 * fetch the Robolectric jars.
 */
class ScrollAnchorTest {

    // The remembered height starts at this sentinel, so a negative value means “not yet measured”.
    private val unmeasured = -1

    // ================================================================
    // RULE A — scrollAnchorShift: what one re-measurement contributes.
    // ================================================================

    @Test
    fun theFirstMeasurementContributesNothing() {
        assertEquals(0, scrollAnchorShift(previousHeight = unmeasured, height = 480))
    }

    @Test
    fun everyNegativeSentinelContributesNothing() {
        assertEquals(0, scrollAnchorShift(previousHeight = -7, height = 480))
        assertEquals(0, scrollAnchorShift(previousHeight = -2, height = 0))
    }

    @Test
    fun anUnchangedHeightContributesNothing() {
        assertEquals(0, scrollAnchorShift(previousHeight = 480, height = 480))
        assertEquals(0, scrollAnchorShift(previousHeight = 0, height = 0))
    }

    @Test
    fun aRealGrowthAccumulatesItsPositiveDifference() {
        assertEquals(240, scrollAnchorShift(previousHeight = 480, height = 720))
    }

    @Test
    fun aRealShrinkAccumulatesItsNegativeDifference() {
        assertEquals(-420, scrollAnchorShift(previousHeight = 720, height = 300))
    }

    @Test
    fun aGrowthThenAShrinkCancelOut() {
        val grown = scrollAnchorShift(previousHeight = 480, height = 720)
        val shrunk = scrollAnchorShift(previousHeight = 720, height = 480)
        assertEquals(0, grown + shrunk)
    }

    // ================================================================
    // RULE B — anchoredScrollOffset: where the pending shift lands.
    // ================================================================

    @Test
    fun atTheTopANonZeroShiftStaysPut() {
        // Nothing above the viewport to compensate for, so the offset does not move at all.
        assertEquals(0, anchoredScrollOffset(current = 0, shift = 240, maxValue = 2000))
    }

    @Test
    fun atTheTopANegativeShiftAlsoStaysPut() {
        assertEquals(0, anchoredScrollOffset(current = 0, shift = -240, maxValue = 2000))
    }

    @Test
    fun aNegativeShiftIsClampedAtTheTop() {
        assertEquals(0, anchoredScrollOffset(current = 100, shift = -400, maxValue = 2000))
    }

    @Test
    fun aPositiveShiftIsClampedAtMaxValue() {
        assertEquals(2000, anchoredScrollOffset(current = 1800, shift = 900, maxValue = 2000))
    }

    @Test
    fun anOrdinaryShiftMovesByExactlyThatMuch() {
        assertEquals(840, anchoredScrollOffset(current = 600, shift = 240, maxValue = 5000))
        assertEquals(360, anchoredScrollOffset(current = 600, shift = -240, maxValue = 5000))
    }
}
