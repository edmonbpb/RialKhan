package com.rialkhan.app.data.media

import com.rialkhan.app.data.local.entity.ReceiptMediaEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain JUnit over the budget rule alone — no Android, no Room, no files. [ReceiptMediaStore.survivors]
 * is the only place that decides which pictures a full store throws away, so the two ways it could be
 * wrong (evicting the newest receipt, or never terminating on one oversized file) are pinned here
 * rather than discovered on a phone.
 */
class ReceiptMediaBudgetTest {

    private fun record(bytes: Long, createdAt: Long) = MediaRecord(bytes, createdAt)

    @Test
    fun overBudgetEvictsTheOldestAndNeverTheNewest() {
        val entries = listOf(
            1L to record(100L, 1_000L),
            2L to record(100L, 2_000L),
            3L to record(100L, 3_000L)
        )

        assertEquals(listOf(2L, 3L), ReceiptMediaStore.survivors(entries, maxBytes = 250L, maxCount = 10))
    }

    @Test
    fun aBudgetThatAlreadyHoldsEvictsNothing() {
        val entries = listOf(
            1L to record(100L, 1_000L),
            2L to record(100L, 2_000L),
            3L to record(100L, 3_000L)
        )

        assertEquals(
            listOf(1L, 2L, 3L),
            ReceiptMediaStore.survivors(entries, maxBytes = 300L, maxCount = 3)
        )
    }

    @Test
    fun oneFileBiggerThanTheWholeBudgetIsDroppedAndThePassTerminates() {
        // The giant can never fit, so it goes on its own — and it must not drag the two receipts that
        // do fit out of the store with it.
        val entries = listOf(
            1L to record(40L, 1_000L),
            2L to record(500L, 2_000L),
            3L to record(40L, 3_000L)
        )

        assertEquals(
            listOf(1L, 3L),
            ReceiptMediaStore.survivors(entries, maxBytes = 100L, maxCount = 10)
        )
        // Even a store holding nothing but the giant answers in one pass instead of looping.
        assertEquals(
            emptyList<Long>(),
            ReceiptMediaStore.survivors(listOf(9L to record(500L, 1L)), maxBytes = 100L, maxCount = 10)
        )
    }

    @Test
    fun theCountBudgetEvictsEvenWhileTheByteBudgetHolds() {
        val entries = (1L..5L).map { it to record(1L, it) }

        assertEquals(
            listOf(3L, 4L, 5L),
            ReceiptMediaStore.survivors(entries, maxBytes = 60_000_000L, maxCount = 3)
        )
    }

    @Test
    fun anEmptyStoreSurvivesAndAFullyClosedBudgetKeepsNothing() {
        assertEquals(emptyList<Long>(), ReceiptMediaStore.survivors(emptyList(), maxBytes = 300L, maxCount = 3))
        assertEquals(
            emptyList<Long>(),
            ReceiptMediaStore.survivors(listOf(1L to record(1L, 1L)), maxBytes = 0L, maxCount = 0)
        )
    }

    @Test
    fun equalTimestampsStillEvictOldestFirst() {
        // Two receipts saved inside the same millisecond: the id is the tie-break, so the pass cannot
        // depend on the order Room happened to hand the rows over in.
        val entries = listOf(
            3L to record(100L, 7L),
            1L to record(100L, 7L),
            2L to record(100L, 7L)
        )

        assertEquals(listOf(2L, 3L), ReceiptMediaStore.survivors(entries, maxBytes = 250L, maxCount = 10))
    }

    @Test
    fun theNamingRuleIsTheOneTheDriveLaneShares() {
        assertEquals("receipt_42.jpg", ReceiptMediaEntity.fileNameFor(42L))
    }

    @Test
    fun theShippedBudgetIsTheOneTheDesignNames() {
        assertEquals(60_000_000L, ReceiptMediaStore.MAX_MEDIA_BYTES)
        assertEquals(800, ReceiptMediaStore.MAX_MEDIA_COUNT)
    }

    @Test
    fun theEvictionReasonCountsInPersianDigitsAndKeepsTheAmountAlive() {
        val reason = ReceiptMediaStore.prunedFa(3)
        assertTrue("count should read as Persian digits: $reason", reason.contains("۳"))
        assertTrue("must name the history it did not touch: $reason", reason.contains("تاریخچه"))
    }
}
