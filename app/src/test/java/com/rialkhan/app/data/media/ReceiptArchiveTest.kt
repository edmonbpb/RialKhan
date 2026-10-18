package com.rialkhan.app.data.media

import com.rialkhan.app.data.local.dao.ReceiptMediaDao
import com.rialkhan.app.data.local.entity.ReceiptMediaEntity
import com.rialkhan.app.util.ImageEncoder
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The archive lane (docs/reports/raw/receipt-photo-quality-contract-2026-10-18.md), tested in the two
 * halves the contract is written in: WHICH bytes get stored for one capture, and whether the store
 * keeps exactly those bytes.
 *
 * Bare JVM only. Robolectric cannot run on this host (measured, and written up in
 * `ReceiptMediaStoreTest`: its android-all sandbox jar is fetched over a network this machine does not
 * have), so nothing here may hold an `android.graphics.Bitmap`. That is why the byte path is exercised
 * through `ImageEncoder.chooseArchiveBytes`, which takes the encoder as an argument: the fake encoder
 * records the limits the real path would hand to `Bitmap.compress`, so the bound and the numbers it
 * picks are pinned by a test that runs here.
 *
 * What a green run here does NOT prove, said plainly because the contract asks for measurements rather
 * than claims:
 *  - that a bigger archive is readable by a second AI. The contract still owes that run against a fresh
 *    capture, checking the printed date and not the amount, and until it exists 2560/92 is a proposal.
 *  - that `ImageEncoder.archiveFor` picks the same limits, since its `Bitmap` argument needs Android. It
 *    branches on the same `archiveKeepsOriginal` bound the tests below pin; the pairing is checked by
 *    reading, not from here.
 *  - what a capture costs on the handset: whether CameraX's still on SM-A155F is over the bound, and how
 *    many bytes a 2560/92 re-encode leaves. That is the device turn's, and the budget arithmetic below
 *    is labelled an estimate for exactly that reason.
 */
class ReceiptArchiveTest {

    @get:Rule
    val receiptsFolder = TemporaryFolder()

    private lateinit var dao: ArchiveTable
    private lateinit var dir: File
    private lateinit var store: ReceiptMediaStore

    /** A capture inside the bound, wearing a JPEG's head and tail so a truncated write would show. */
    private fun capture(bytes: Int): ByteArray = ByteArray(bytes).also { body ->
        body[0] = 0xFF.toByte()
        body[1] = 0xD8.toByte()
        body[bytes - 2] = 0xFF.toByte()
        body[bytes - 1] = 0xD9.toByte()
    }

    @Before
    fun setUp() {
        dao = ArchiveTable()
        dir = receiptsFolder.newFolder("receipts")
        store = ReceiptMediaStore(dao, dir)
    }

    // ---- which bytes get stored -------------------------------------------------------------

    @Test
    fun aCaptureInsideTheBoundIsTheBytesThatCameOffTheSensor() {
        val raw = capture(145_187)
        val encoderCalls = AtomicInteger(0)

        val stored = ImageEncoder.chooseArchiveBytes(raw) { _, _ ->
            encoderCalls.incrementAndGet()
            ByteArray(1)
        }

        // The same array, not a copy of it and not a fresh encode: what lands on disk is the camera's
        // own file, which is the whole point of the lane.
        assertSame("a kept capture may not be re-encoded or rebuilt through a new buffer", raw, stored)
        assertEquals("the kept path must not call the encoder at all", 0, encoderCalls.get())
    }

    @Test
    fun theBoundDecidesOnTheByteCountAndNothingElse() {
        assertTrue(
            "a capture of exactly ARCHIVE_MAX_BYTES has to be kept, or the bound says something else",
            ImageEncoder.archiveKeepsOriginal(capture(ImageEncoder.ARCHIVE_MAX_BYTES)),
        )
        assertTrue(
            "one byte over the bound may not be kept: on a 50 MP sensor that is megabytes per receipt, " +
                "and the bound is what stops the archive eating the phone",
            !ImageEncoder.archiveKeepsOriginal(capture(ImageEncoder.ARCHIVE_MAX_BYTES + 1)),
        )
    }

    @Test
    fun anOversizedCaptureIsReencodedAtTheArchiveLimitsAndNotTheModelLimits() {
        val raw = capture(ImageEncoder.ARCHIVE_MAX_BYTES + 1)
        val asked = mutableListOf<Pair<Int, Int>>()

        val stored = ImageEncoder.chooseArchiveBytes(raw) { edge, quality ->
            asked += edge to quality
            byteArrayOf(9, 9, 9)
        } ?: throw AssertionError("the archive path produced no bytes")

        assertEquals("exactly one encode may be asked for: $asked", 1, asked.size)
        assertEquals(
            "the archive re-encodes at the archive limits, so the small print survives",
            listOf(ImageEncoder.ARCHIVE_MAX_EDGE to ImageEncoder.ARCHIVE_QUALITY),
            asked,
        )
        assertEquals(
            "those limits are the contract's written proposal (2560 px at quality 92)",
            listOf(2560 to 92),
            asked,
        )
        assertArrayEquals(byteArrayOf(9, 9, 9), stored)
    }

    /**
     * The lane lands in steps, so a caller with no capture bytes must not regress. And the model's own
     * input must not move either: SPEC.md §2.1's ceiling is 1200 px at quality 85, and this change was
     * explicitly not allowed to alter what the vision request sends.
     */
    @Test
    fun noCaptureBytesStoresWhatWasStoredBeforeTheArchiveLaneExisted() {
        assertEquals(
            "SPEC.md §2.1 caps the vision image; the archive must not move the model's input",
            1200,
            ImageEncoder.VISION_MAX_EDGE,
        )
        assertEquals("the model's quality is unchanged too", 85, ImageEncoder.JPEG_QUALITY)

        val asked = mutableListOf<Pair<Int, Int>>()
        ImageEncoder.chooseArchiveBytes(null) { edge, quality ->
            asked += edge to quality
            ByteArray(1)
        }

        assertEquals(
            "absent capture bytes fall back to the encode the store made before this lane",
            listOf(ImageEncoder.VISION_MAX_EDGE to ImageEncoder.JPEG_QUALITY),
            asked,
        )
    }

    /**
     * A capture file that read back empty is not "a small capture": filed as-is it would be a zero-byte
     * picture with a history row pointing at it, which is worse than no picture at all.
     */
    @Test
    fun aCaptureThatReadBackAsNothingIsNotFiledAsAPicture() {
        val empty = ByteArray(0)
        val asked = mutableListOf<Pair<Int, Int>>()

        val stored = ImageEncoder.chooseArchiveBytes(empty) { edge, quality ->
            asked += edge to quality
            byteArrayOf(7, 7)
        } ?: throw AssertionError("the fallback encode produced no bytes")

        assertNotSame("an empty capture may never become the stored archive", empty, stored)
        assertEquals(
            "with no capture to keep, today's encode is the answer, not an archive-sized one",
            listOf(ImageEncoder.VISION_MAX_EDGE to ImageEncoder.JPEG_QUALITY),
            asked,
        )
    }

    // ---- the bytes, from the caller to the disk and back ------------------------------------

    /**
     * The same-frame invariant of the contract's Design 4: the stored picture must be the frame that
     * produced the stored amount. Traced end to end - the capture's bytes in, the decision, the file on
     * disk - because any one of those steps could quietly substitute a different picture and nothing on
     * a screen would notice.
     */
    @Test
    fun theArchiveTravelsUnchangedFromTheCaptureToTheFileOnDisk() {
        runBlocking {
            val raw = capture(300_000)
            val chosen = ImageEncoder.chooseArchiveBytes(raw) { _, _ ->
                throw AssertionError("a capture this size must be kept, never re-encoded")
            } ?: throw AssertionError("the kept archive came back as nothing")

            val row = store.attach(55L, chosen, width = 900, height = 1_200)
            assertNotNull(row)

            assertArrayEquals(
                "the file must be the very bytes the camera wrote, with no re-compression on the way in",
                raw,
                File(dir, "receipt_55.jpg").readBytes(),
            )
            assertArrayEquals("readBytes must hand back that same frame", raw, store.readBytes(55L))
            assertEquals(raw.size.toLong(), row!!.bytes)
            assertTrue(
                "a kept archive is larger than the thumbnail the old path stored, and the row says so",
                row.bytes > 145_187L,
            )
        }
    }

    @Test
    fun removeDeletesTheArchiveFileAndItsRowTogether() {
        runBlocking {
            store.attach(7L, capture(200_000), width = 2_560, height = 1_920)
            val file = File(dir, "receipt_7.jpg")
            assertTrue(file.isFile)

            store.remove(7L)

            assertTrue("the archive outlived its row: ${file.absolutePath}", !file.exists())
            assertNull(dao.getByIdSync(7L))
            assertNull(store.readBytes(7L))
            assertNull(store.fileFor(7L))
        }
    }

    @Test
    fun clearAllDeletesEveryArchiveFile() {
        runBlocking {
            listOf(81L, 82L).forEach { store.attach(it, capture(160_000), 2_560, 1_920) }

            store.clearAll()

            val left = dir.listFiles()?.toList().orEmpty()
            assertEquals("no archive may survive clearAll, found: $left", emptyList<File>(), left)
            assertTrue(dao.all.isEmpty())
        }
    }

    // ---- what the bigger file does to the budget --------------------------------------------

    /**
     * The arithmetic written beside `MAX_MEDIA_BYTES`, pinned so the comment cannot drift away from the
     * constants. An ESTIMATE, not a measured head-room: the contract still owes the real SM-A155F
     * archive size, and nothing here claims the phone will really produce 2,500,000-byte captures.
     */
    @Test
    fun theByteBudgetIsWhatBindsFirstForArchivedReceipts() {
        val receiptsAtTheWorstCaseBound =
            ReceiptMediaStore.MAX_MEDIA_BYTES / ImageEncoder.ARCHIVE_MAX_BYTES

        assertEquals(
            "receipts that fit under the shipped byte budget at the archive bound: the budget was NOT " +
                "silently re-sized by this lane, so 60,000,000 / 2,500,000 = 24",
            24L,
            receiptsAtTheWorstCaseBound,
        )
        assertTrue(
            "the byte budget evicts long before the 800-row cap, so MAX_MEDIA_COUNT is not the " +
                "constraint this change moves",
            ReceiptMediaStore.MAX_MEDIA_COUNT > receiptsAtTheWorstCaseBound.toInt(),
        )
        assertEquals(
            "at the measured thumbnail size the same budget held about 413 receipts, which is the " +
                "retention the archive costs",
            413L,
            ReceiptMediaStore.MAX_MEDIA_BYTES / 145_187L,
        )
    }

    /**
     * The budget rule at the archive's worst case rather than at the 300-byte budgets the other store
     * tests inject: 25 receipts of ARCHIVE_MAX_BYTES do not fit under MAX_MEDIA_BYTES, so the oldest
     * goes and the newest 24 stay.
     */
    @Test
    fun aStoreFullOfArchiveSizedReceiptsEvictsTheOldestUntilTheByteBudgetHolds() {
        val entries = (1L..25L).map { id -> id to MediaRecord(ImageEncoder.ARCHIVE_MAX_BYTES.toLong(), id) }

        val kept = ReceiptMediaStore.survivors(entries)

        assertEquals(24, kept.size)
        assertTrue("the newest receipt is never the one evicted", 25L in kept)
        assertTrue("the oldest is the one that went", 1L !in kept)
    }

    /**
     * One worst-case archive is a small fraction of the total budget, so the "drop anything that alone
     * exceeds maxBytes" rule inside `survivors` must not fire on a real receipt. If ARCHIVE_MAX_BYTES
     * were ever raised above MAX_MEDIA_BYTES, every picture would be deleted the moment it was written.
     */
    @Test
    fun oneArchiveIsFarTooSmallToBeTreatedAsAnOversizedFile() {
        val entries = listOf(1L to MediaRecord(ImageEncoder.ARCHIVE_MAX_BYTES.toLong(), 1L))

        assertEquals(listOf(1L), ReceiptMediaStore.survivors(entries))
    }
}

/**
 * The media table as a list, for this file only. `ReceiptMediaStoreTest` keeps its own private fake and
 * the two are not shared: a fake in the open is the file someone edits to suit the test that failed
 * last. It re-emits like Room's flows, because the store reads its budget through `getAll`.
 */
private class ArchiveTable : ReceiptMediaDao {

    private val rows = MutableStateFlow(emptyList<ReceiptMediaEntity>())

    val all: List<ReceiptMediaEntity> get() = rows.value

    override fun getAll(): Flow<List<ReceiptMediaEntity>> = rows

    override fun getById(historyId: Long): Flow<ReceiptMediaEntity?> = rows.map { list ->
        list.firstOrNull { it.historyId == historyId }
    }

    override suspend fun getByIdSync(historyId: Long): ReceiptMediaEntity? =
        all.firstOrNull { it.historyId == historyId }

    override fun getUnsynced(): Flow<List<ReceiptMediaEntity>> = rows.map { list ->
        list.filter { it.remoteId == null }
    }

    override suspend fun getByIdListSync(ids: List<Long>): List<ReceiptMediaEntity> =
        all.filter { it.historyId in ids }

    override suspend fun insert(item: ReceiptMediaEntity): Long {
        rows.value = rows.value.filterNot { it.historyId == item.historyId } + item
        return item.historyId
    }

    override suspend fun deleteByHistoryId(historyId: Long): Int {
        val before = rows.value.size
        rows.value = rows.value.filterNot { it.historyId == historyId }
        return before - rows.value.size
    }

    override suspend fun clearAll(): Int {
        val count = rows.value.size
        rows.value = emptyList()
        return count
    }

    override fun totalCount(): Flow<Int> = rows.map { it.size }

    override fun totalBytes(): Flow<Long?> = rows.map { list -> list.sumOf { it.bytes } }
}
