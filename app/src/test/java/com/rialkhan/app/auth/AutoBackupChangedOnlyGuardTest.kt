package com.rialkhan.app.auth

import com.google.gson.Gson
import com.rialkhan.app.data.local.entity.ChatMessageEntity
import com.rialkhan.app.data.local.entity.HistoryItemEntity
import com.rialkhan.app.data.local.entity.ReceiptMediaEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B-53 — plain JUnit over the fingerprint the automatic Drive backup compares between two ticks.
 *
 * The whole «فقط وقتی داده عوض شده» promise of that register row lives in one question: does the
 * value a tick computes for unchanged data equal the value the last successful backup recorded? If
 * it does not, the tick re-uploads the entire document and every receipt picture on it — on the
 * owner's own API budget, with no press behind it. So the ways this function could be wrong are
 * pinned here rather than discovered on a handset:
 *
 *  * folding in a wall clock (the payload's own `exportedAtEpochMs`, or the seal's random IV) makes
 *    every tick look changed — the failure the register predicts and the one the brief names as the
 *    single deliberate break for this guard;
 *  * folding in [ReceiptMediaEntity.remoteId] or [ReceiptMediaEntity.uploadedAt] makes the tick
 *    *after* a successful push look changed, which loops forever;
 *  * ignoring an in-place edit (a note on an existing row) hides a change the user did make.
 *
 * No Android, no Room, no socket and no Robolectric: [backupFingerprintOf] is a function over three
 * row lists, which is exactly why the feature has a testable core at all.
 */
class AutoBackupChangedOnlyGuardTest {

    private val epoch = 1_791_300_000_000L

    private fun historyRow(
        id: Long = 1L,
        timestamp: Long = epoch,
        rialAmount: Long = 500_000L,
        notes: String? = null,
    ) = HistoryItemEntity(
        id = id,
        rawAmount = "۵۰۰٬۰۰۰",
        rialAmount = rialAmount,
        tomanAmount = rialAmount / 10L,
        tomanWords = "پانصد هزار تومان",
        timestamp = timestamp,
        type = HistoryItemEntity.TYPE_SCAN,
        receiptType = HistoryItemEntity.RECEIPT_TYPE_RECEIPT,
        notes = notes,
    )

    private fun chatRow(id: Long = 1L, timestamp: Long = epoch) = ChatMessageEntity(
        id = id,
        role = ChatMessageEntity.ROLE_USER,
        messageText = "چقدر مانده؟",
        timestamp = timestamp,
    )

    private fun mediaRow(historyId: Long = 1L, createdAt: Long = epoch) = ReceiptMediaEntity(
        historyId = historyId,
        fileName = ReceiptMediaEntity.fileNameFor(historyId),
        bytes = 41_000L,
        width = 800,
        height = 1_200,
        createdAt = createdAt,
    )

    private fun fingerprint(
        history: List<HistoryItemEntity> = listOf(historyRow()),
        chat: List<ChatMessageEntity> = listOf(chatRow()),
        media: List<ReceiptMediaEntity> = listOf(mediaRow()),
    ) = backupFingerprintOf(history, chat, media)

    @Test
    fun theSameRowsAlwaysFingerprintTheSame() {
        val first = fingerprint()
        val second = fingerprint(
            history = listOf(historyRow()),
            chat = listOf(chatRow()),
            media = listOf(mediaRow()),
        )

        assertEquals(
            "reading the very same rows again must not invent a change: that is a push with no press behind it",
            first,
            second,
        )
    }

    @Test
    fun everyTableContributesItsOwnCountAndItsOwnNewestChangeStamp() {
        val empty = backupFingerprintOf(emptyList(), emptyList(), emptyList())

        assertTrue(
            "an empty history must read as a count of 0 with a stamp of 0, not as a missing section: $empty",
            empty.startsWith("h:0:0:"),
        )
        assertEquals(
            "the three sections are the three tables the backup carries, in the payload's order",
            3,
            empty.split(";").size,
        )

        val oneRow = fingerprint(
            history = listOf(historyRow(timestamp = 1_700_000_000_000L)),
            chat = listOf(chatRow(timestamp = 1_600_000_000_000L)),
            media = listOf(mediaRow(createdAt = 1_500_000_000_000L)),
        )
        val sections = oneRow.split(";")

        assertEquals("h:1:1700000000000", sections[0].substringBeforeLast(":"))
        assertEquals("c:1:1600000000000", sections[1].substringBeforeLast(":"))
        assertEquals("m:1:1500000000000", sections[2].substringBeforeLast(":"))
    }

    @Test
    fun oneNewHistoryRowChangesTheFingerprint() {
        assertNotEquals(
            "a row the account has never seen has to be worth a push, or the backup quietly stops covering new spending",
            fingerprint(history = listOf(historyRow(id = 1L))),
            fingerprint(history = listOf(historyRow(id = 1L), historyRow(id = 2L, timestamp = epoch + 1L))),
        )
    }

    @Test
    fun anEditInsideAnExistingRowChangesTheFingerprint() {
        assertNotEquals(
            "HistoryDao.update writes a row in place, so count and newest stamp stay put — only the " +
                "per-row digest can see an edited note, and without it the edit is never backed up",
            fingerprint(history = listOf(historyRow(notes = null))),
            fingerprint(history = listOf(historyRow(notes = "اجاره آپارتمان"))),
        )
    }

    @Test
    fun aRowMovedBetweenTwoExistingRowsChangesTheFingerprint() {
        val before = listOf(historyRow(id = 1L, rialAmount = 100L), historyRow(id = 2L, rialAmount = 200L))
        val after = listOf(historyRow(id = 1L, rialAmount = 200L), historyRow(id = 2L, rialAmount = 100L))

        assertNotEquals(
            "a commutative digest still sees an amount swapped between two ids, because each row is " +
                "hashed together with its own id",
            backupFingerprintOf(before, listOf(chatRow()), listOf(mediaRow())),
            backupFingerprintOf(after, listOf(chatRow()), listOf(mediaRow())),
        )
    }

    @Test
    fun deletingTheNewestRowStillCountsAsAChange() {
        val twoRows = listOf(historyRow(id = 1L), historyRow(id = 2L, timestamp = epoch + 5L))
        val oneRow = listOf(historyRow(id = 1L))

        assertNotEquals(
            "a row the user deleted is data the account must be told about, not an unchanged table",
            fingerprint(history = twoRows),
            fingerprint(history = oneRow),
        )
    }

    @Test
    fun theOrderTheDaoHandsRowsBackInDoesNotMoveTheFingerprint() {
        val newestFirst = listOf(historyRow(id = 2L), historyRow(id = 1L))
        val oldestFirst = listOf(historyRow(id = 1L), historyRow(id = 2L))

        assertEquals(
            "history is read ORDER BY timestamp DESC and chat ORDER BY timestamp ASC: a fingerprint that " +
                "cared about position would report a change on every read of one of the two",
            backupFingerprintOf(newestFirst, listOf(chatRow()), listOf(mediaRow())),
            backupFingerprintOf(oldestFirst, listOf(chatRow()), listOf(mediaRow())),
        )
    }

    @Test
    fun theWallClockStampTheDocumentCarriesIsNotPartOfTheFingerprint() {
        val rows = listOf(historyRow())
        val chat = listOf(chatRow())
        val media = listOf(mediaRow())
        val gson = Gson()

        // This is the case that would otherwise make the feature fire on every tick: `BackupPayload`
        // defaults `exportedAtEpochMs` to System.currentTimeMillis() and neither payload reader ever
        // passes a value, so two serialisations of identical rows are two different documents.
        val earlier = BackupPayload(exportedAtEpochMs = 1_000L, history = rows, chat = chat, media = media)
        val later = BackupPayload(exportedAtEpochMs = 2_000L, history = rows, chat = chat, media = media)

        assertNotEquals(
            "if the serialised document were equal here, the register's warning about a content hash " +
                "would be wrong and hashing the file would have been the cheaper design",
            gson.toJson(earlier),
            gson.toJson(later),
        )
        assertEquals(
            "the fingerprint is built from the rows, so the same data with a different export time has " +
                "to compare equal — making this line read the payload's clock instead is the break that " +
                "turns this test red",
            backupFingerprintOf(earlier.history, earlier.chat, earlier.media),
            backupFingerprintOf(later.history, later.chat, later.media),
        )
    }

    @Test
    fun theDriveIdsAPushWritesBackDoNotChangeTheFingerprint() {
        val neverSent = listOf(mediaRow())
        val justPushed = listOf(
            mediaRow().copy(
                remoteId = "1AbCdEfGhIjKlMnOpQrStUvWxYz",
                uploadedAt = System.currentTimeMillis(),
            ),
        )

        assertEquals(
            "recordRemoteId stamps the media rows *as a push finishes*, so a fingerprint that read " +
                "remoteId or uploadedAt would look changed right after every successful backup and " +
                "push again on the next tick, forever",
            backupFingerprintOf(listOf(historyRow()), listOf(chatRow()), neverSent),
            backupFingerprintOf(listOf(historyRow()), listOf(chatRow()), justPushed),
        )
    }

    @Test
    fun aReceiptPictureArrivingAllOnItsOwnChangesTheFingerprint() {
        assertNotEquals(
            "a picture can land beside a row that was already backed up (the media store writes after " +
                "the history insert), so the media table gets its own count, stamp and digest",
            fingerprint(media = listOf(mediaRow(historyId = 1L, createdAt = epoch))),
            fingerprint(media = listOf(mediaRow(historyId = 2L, createdAt = epoch + 60_000L))),
        )
    }
}
