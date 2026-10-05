package com.rialkhan.app.data.media

import com.rialkhan.app.data.local.dao.ReceiptMediaDao
import com.rialkhan.app.data.local.entity.ReceiptMediaEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The store over a real folder and a fake table, because every promise this class makes is about the
 * pair: a row and the file it points at must appear together, be read together, and go together.
 * Whether the bytes actually reached the disk is only answerable with a real filesystem, so the
 * folder is a [TemporaryFolder] rather than an in-memory map.
 *
 * Robolectric is deliberately not used: this host cannot fetch Robolectric's android-all sandbox jar
 * (measured — `MavenArtifactFetcher` dies on a `SocketException`), so an Android-context test would
 * never run here at all. Two things consequently are NOT proven in this file and are proven on the
 * phone instead: that Room generated the table, and that the `history_items` FK cascade drops a media
 * row when its history row goes. What the store does about that cascade — namely that it cannot
 * happen through this class, so deleting history must call [ReceiptMediaStore.remove] — is asserted
 * below.
 *
 * The byte budget is injected as `300` rather than read as the shipped 60 MB, so the eviction path is
 * reachable with three small fixtures instead of six hundred JPEGs.
 */
class ReceiptMediaStoreTest {

    @get:Rule
    val receiptsFolder = TemporaryFolder()

    private lateinit var dao: FakeReceiptMediaDao
    private lateinit var dir: File
    private lateinit var store: ReceiptMediaStore

    @Before
    fun setUp() {
        dao = FakeReceiptMediaDao()
        dir = receiptsFolder.newFolder("receipts")
        store = ReceiptMediaStore(dao, dir)
    }

    @Test
    fun attachWritesTheFileAndItsRowTogether() {
        runBlocking {
            val jpeg = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)

            val stored = store.attach(11L, jpeg, width = 1_200, height = 900)

            assertNotNull(stored)
            assertEquals(11L, stored!!.historyId)
            assertEquals("receipt_11.jpg", stored.fileName)
            assertEquals(jpeg.size.toLong(), stored.bytes)
            assertEquals(1_200, stored.width)
            assertEquals(900, stored.height)
            assertNull("the backup lane has not run yet", stored.remoteId)
            assertNull(stored.uploadedAt)
            assertArrayEquals(jpeg, File(dir, "receipt_11.jpg").readBytes())
            assertEquals(1, dao.all.size)
            dir.listFiles()?.forEach { file ->
                assertTrue("no .tmp may survive a write: ${file.name}", !file.name.endsWith(".tmp"))
            }
        }
    }

    @Test
    fun readBytesReturnsExactlyWhatWasAttached() {
        runBlocking {
            val jpeg = ByteArray(256) { (it % 17).toByte() }
            store.attach(1L, jpeg, width = 640, height = 480)

            assertArrayEquals(jpeg, store.readBytes(1L))
        }
    }

    @Test
    fun removeLeavesNeitherTheFileNorTheRow() {
        runBlocking {
            store.attach(2L, ByteArray(32) { 7 }, width = 100, height = 100)

            store.remove(2L)

            assertTrue(!File(dir, "receipt_2.jpg").exists())
            assertNull(dao.getByIdSync(2L))
            assertTrue(dao.all.isEmpty())
        }
    }

    @Test
    fun aSecondAttachForTheSameHistoryIdReplacesFileAndRow() {
        runBlocking {
            store.attach(3L, ByteArray(40) { 1 }, width = 800, height = 600)
            val replacement = ByteArray(60) { 2 }

            val stored = store.attach(3L, replacement, width = 1_200, height = 1_000)

            assertNotNull(stored)
            assertEquals(1, dao.all.size)
            assertEquals(60L, stored!!.bytes)
            assertEquals(1_200, stored.width)
            assertArrayEquals(replacement, store.readBytes(3L))
        }
    }

    @Test
    fun pruningDeletesTheEvictedFileFromDiskAndKeepsTheNewest() {
        runBlocking {
            val tinyStore = ReceiptMediaStore(dao, dir, maxBytes = 300L, maxCount = 10)

            assertNotNull(tinyStore.attach(21L, ByteArray(150) { 1 }, 100, 100))
            assertNotNull(tinyStore.attach(22L, ByteArray(150) { 2 }, 100, 100))
            assertNotNull(tinyStore.attach(23L, ByteArray(150) { 3 }, 100, 100))

            // 3 × 150 is over a 300 budget, so the third attach evicted one picture. All three were
            // stamped in the same millisecond, so `survivors` broke the tie by id and the lowest —
            // the oldest insert — is the one that went. `ReceiptMediaBudgetTest` pins the
            // createdAt ordering itself, where a fake clock can space the entries out.
            assertTrue("the oldest picture should be gone", !File(dir, "receipt_21.jpg").exists())
            assertNull(dao.getByIdSync(21L))
            assertTrue(File(dir, "receipt_22.jpg").isFile)
            assertTrue(File(dir, "receipt_23.jpg").isFile)
            assertEquals(2, dao.all.size)
        }
    }

    @Test
    fun aRowWhoseFileWasDeletedReadsAsNothingInsteadOfThrowing() {
        runBlocking {
            store.attach(31L, ByteArray(24) { 9 }, width = 100, height = 100)
            assertTrue(File(dir, "receipt_31.jpg").delete())

            assertNull(store.readBytes(31L))
            assertNull(store.fileFor(31L))
            // The row survives on purpose: it is what lets the UI say «the picture is gone».
            assertNotNull(dao.getByIdSync(31L))
        }
    }

    @Test
    fun clearAllRemovesEveryRowAndEveryFile() {
        runBlocking {
            listOf(41L, 42L, 43L).forEach { store.attach(it, ByteArray(16) { 5 }, 100, 100) }

            store.clearAll()

            assertTrue(dao.all.isEmpty())
            val left = dir.listFiles()?.toList().orEmpty()
            assertEquals("no picture should survive clearAll, found: $left", emptyList<File>(), left)
        }
    }

    /**
     * The deleting screens are the only thing that can drop a stored picture: the FK cascade removes
     * the media *row*, and a row's absence is not a file's absence. So `remove` must be the call every
     * delete path makes, and this test pins that it actually reaches the disk.
     */
    @Test
    fun removeIsWhatDeletesTheFileBecauseTheTableCannot() {
        runBlocking {
            store.attach(51L, ByteArray(64) { 3 }, width = 400, height = 400)
            val file = File(dir, "receipt_51.jpg")
            assertTrue(file.isFile)

            dao.deleteByHistoryId(51L)
            assertTrue("deleting only the row must leave the file, which is the bug wiring guards", file.isFile)

            store.remove(51L)
            assertTrue(!file.exists())
        }
    }

    @Test
    fun prunedNoticeCountsInPersianDigitsAndKeepsTheMoneyPromise() {
        val notice = ReceiptMediaStore.prunedFa(3)
        assertTrue("the count must read in Persian digits: $notice", notice.contains('۳'))
        assertTrue("no Latin digit may leak into the Persian notice: $notice", !notice.any { it in '0'..'9' })
    }

    @Test
    fun recordRemoteIdStampsTheRowThatWasSentAndIgnoresEverythingElse() {
        runBlocking {
            store.attach(61L, ByteArray(20) { 1 }, width = 100, height = 100)
            store.recordRemoteId(61L, "DRIVE-61")
            assertEquals("DRIVE-61", dao.getByIdSync(61L)?.remoteId)
            assertNotNull("the moment of the write is what the settings screen shows", dao.getByIdSync(61L)?.uploadedAt)

            // A blank id means Drive did not name a file; keeping the row unsynced is what lets the
            // next press retry rather than pretend the picture is safe.
            store.recordRemoteId(61L, "  ")
            assertEquals("DRIVE-61", dao.getByIdSync(61L)?.remoteId)

            // A row evicted by the budget while the upload was in flight must not come back to life.
            store.recordRemoteId(99L, "DRIVE-99")
            assertNull(dao.getByIdSync(99L))
        }
    }

    /**
     * A restore replaces `history_items`, and a picture is filed under the id of the row it came from.
     * Without this pass an old photo of receipt 7 would follow whatever new row 7 becomes — a real
     * amount wearing the wrong paper.
     */
    @Test
    fun reconcileDropsPicturesWhoseRowIsGoneAndKeepsWhatStillMatches() {
        runBlocking {
            store.attach(71L, ByteArray(20) { 1 }, width = 100, height = 100)
            store.attach(72L, ByteArray(20) { 2 }, width = 100, height = 100)
            File(dir, "notes.txt").writeText("not ours")
            File(dir, "receipt_73.jpg.tmp").writeText("half a rename")

            val dropped = store.reconcileWith(setOf(71L))

            assertEquals(1, dropped)
            assertTrue("the surviving receipt keeps its picture", File(dir, "receipt_71.jpg").isFile)
            assertTrue(!File(dir, "receipt_72.jpg").exists())
            assertNull(dao.getByIdSync(72L))
            assertTrue("a file this store never wrote is left alone", File(dir, "notes.txt").isFile)
            assertTrue("staging debris goes", !File(dir, "receipt_73.jpg.tmp").exists())
        }
    }

    @Test
    fun fileNamesRoundTripThroughTheIdTheyAreBuiltFrom() {
        assertEquals(7L, ReceiptMediaEntity.parseHistoryId(ReceiptMediaEntity.fileNameFor(7L)))
        assertNull(ReceiptMediaEntity.parseHistoryId("notes.txt"))
        assertNull(ReceiptMediaEntity.parseHistoryId("receipt_.jpg"))
        assertNull(ReceiptMediaEntity.parseHistoryId("receipt_abc.jpg"))
        assertNull(ReceiptMediaEntity.parseHistoryId("receipt_-3.jpg"))
        assertNull(ReceiptMediaEntity.parseHistoryId("receipt_07.jpg"))
        assertNull(ReceiptMediaEntity.parseHistoryId("rialkhan_backup.rkb"))
    }

}

/**
 * The table as a list. `getAll` and friends behave like Room's flows — they re-emit on every change —
 * because the store's budget pass reads through the flow and a stale fake would hide a real bug.
 */
private class FakeReceiptMediaDao : ReceiptMediaDao {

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
