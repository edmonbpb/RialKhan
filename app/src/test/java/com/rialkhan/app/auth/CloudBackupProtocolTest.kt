package com.rialkhan.app.auth

import com.google.gson.Gson
import com.rialkhan.app.data.local.entity.ChatMessageEntity
import com.rialkhan.app.data.local.entity.HistoryItemEntity
import com.rialkhan.app.data.local.entity.ReceiptMediaEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The shapes the v2 cloud route depends on: one scoped listing for a whole folder of files, the id
 * Drive hands back for a stored file, and the manifest document that names the receipt pictures
 * without carrying them.
 *
 * Each test pins a failure the account would otherwise never show: a listing that quietly reads the
 * user's My Drive, a "success" for a file whose id was never returned, and a schema-1 copy that a
 * v2 build refuses to open.
 */
class CloudBackupProtocolTest {

    private val gson = Gson()

    // ---- the one listing that covers the whole space -----------------------------------------

    @Test
    fun theWholeSpaceListingIsStillScopedToAppDataFolder() {
        val url = DriveBackupProtocol.listAllUrl()

        assertTrue("a listing without spaces=appDataFolder reads the user's My Drive",
            url.contains("?spaces=appDataFolder&"))
        assertTrue(url.startsWith(DriveBackupProtocol.FILES_BASE))
        assertTrue("trashed files are not backup", url.contains(DriveBackupProtocol.percentEncode("trashed = false")))
        assertFalse("the unscoped endpoint must not be reachable", url.contains("&q=name"))
    }

    @Test
    fun indexMapsEveryNamedFileAndIgnoresWhatHasNoId() {
        val listing = """
            {"files":[
              {"id":"DOC","name":"rialkhan_backup.rkb"},
              {"id":"KEY","name":"rialkhan_key.rkk"},
              {"id":"IMG","name":"receipt_7.jpg"},
              {"name":"no-id-here"},
              {"id":"","name":"receipt_8.jpg"},
              {"id":"NULLNAME","name":null}
            ]}
        """.trimIndent()

        val index = DriveBackupProtocol.indexFiles(listing)

        assertEquals(3, index.size)
        assertEquals("DOC", index[DriveBackupProtocol.BACKUP_FILE_NAME])
        assertEquals("KEY", index[CLOUD_KEY_FILE_NAME])
        assertEquals("IMG", index[ReceiptMediaEntity.fileNameFor(7L)])
        assertFalse("a file with no id cannot be patched or fetched", index.containsKey("no-id-here"))
    }

    @Test
    fun anEmptyOrForeignBodyIndexesAsNothingRatherThanThrowing() {
        assertEquals(emptyMap<String, String>(), DriveBackupProtocol.indexFiles(null))
        assertEquals(emptyMap<String, String>(), DriveBackupProtocol.indexFiles(""))
        assertEquals("a Drive error body is not a listing", emptyMap<String, String>(),
            DriveBackupProtocol.indexFiles("""{"error":{"code":403}}"""))
        assertEquals(emptyMap<String, String>(), DriveBackupProtocol.indexFiles("""{"files":[]}"""))
    }

    // ---- the id Drive returns ----------------------------------------------------------------

    @Test
    fun aStoredFileIsOnlyNamedWhenTheResponseSaysSo() {
        assertEquals("NEW-1", DriveBackupProtocol.storedFileId("""{"id":"NEW-1","name":"receipt_7.jpg"}"""))
        assertNull("a 2xx that named no file is not a confirmed write",
            DriveBackupProtocol.storedFileId("{}"))
        assertNull(DriveBackupProtocol.storedFileId("""{"id":"","name":"x"}"""))
        assertNull(DriveBackupProtocol.storedFileId("""{"id":null}"""))
        assertNull(DriveBackupProtocol.storedFileId(null))
        assertNull(DriveBackupProtocol.storedFileId("not json"))
    }

    // ---- the manifest document ----------------------------------------------------------------

    private fun row(id: Long) = HistoryItemEntity(
        id = id,
        rawAmount = "125000",
        rialAmount = 125_000L,
        tomanAmount = 12_500L,
        tomanWords = "twelve thousand five hundred toman",
        timestamp = 1_700_000_000_000L + id,
        type = HistoryItemEntity.TYPE_SCAN,
        receiptType = HistoryItemEntity.RECEIPT_TYPE_RECEIPT,
        notes = null,
    )

    @Test
    fun theManifestTravelsWithTheRowsAndKeepsItsRemoteIds() {
        val payload = BackupPayload(
            exportedAtEpochMs = 1_700_000_000_000L,
            history = listOf(row(7L), row(8L)),
            chat = listOf(
                ChatMessageEntity(
                    id = 2L,
                    role = ChatMessageEntity.ROLE_USER,
                    messageText = "how much is 125000 rial in toman",
                    timestamp = 1_700_000_000_001L,
                    referencedAmount = 125_000L,
                ),
            ),
            media = listOf(
                ReceiptMediaEntity(
                    historyId = 7L,
                    fileName = ReceiptMediaEntity.fileNameFor(7L),
                    bytes = 90_000L,
                    width = 1_200,
                    height = 900,
                    createdAt = 1_700_000_000_000L,
                    remoteId = "IMG",
                    uploadedAt = 1_700_000_000_500L,
                ),
            ),
        )

        val restored = gson.fromJson(gson.toJson(payload), BackupPayload::class.java)

        assertEquals(BackupPayload.CURRENT_SCHEMA, restored.schemaVersion)
        assertEquals(payload.history, restored.history)
        assertEquals(1, restored.media.size)
        assertEquals("IMG", restored.media.single().remoteId)
        assertEquals(90_000L, restored.media.single().bytes)
    }

    /** A copy written before pictures existed must still open, or an upgrade would lock the user out. */
    @Test
    fun aSchemaOneDocumentStillParsesWithAnEmptyManifest() {
        val legacy = """{"schemaVersion":1,"exportedAtEpochMs":1700000000000,"history":[{""" +
            """"rawAmount":"125000","rialAmount":125000,"tomanAmount":12500,""" +
            """"tomanWords":"x","timestamp":1700000000000,"type":"SCAN"}],"chat":[]}"""

        val payload = gson.fromJson(legacy, BackupPayload::class.java)

        assertEquals(1, payload.schemaVersion)
        assertEquals(1, payload.history.size)
        assertEquals(125_000L, payload.history.single().rialAmount)
        assertTrue(payload.chat.isEmpty())
        assertTrue(payload.media.isEmpty())
    }

    @Test
    fun theKeyDocumentNameIsTheOneTheEngineWritesAndReads() {
        assertEquals("rialkhan_key.rkk", CLOUD_KEY_FILE_NAME)
        assertFalse("the key must not share a name with the backup document",
            CLOUD_KEY_FILE_NAME == DriveBackupProtocol.BACKUP_FILE_NAME)
    }
}
