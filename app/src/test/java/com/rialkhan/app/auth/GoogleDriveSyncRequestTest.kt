package com.rialkhan.app.auth

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.rialkhan.app.data.local.entity.ChatMessageEntity
import com.rialkhan.app.data.local.entity.HistoryItemEntity
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.security.SecureRandom
import javax.crypto.KeyGenerator
import javax.crypto.spec.SecretKeySpec

/**
 * PRD.md §4.6 — the Drive app-data contract and the backup seal, asserted with no socket and no
 * Android runtime.
 *
 * Each test pins one of the defects that made the earlier "backed up to Google Drive" message a
 * false claim: a `multipart/form-data` body Drive rejects, a listing that searches the user's
 * ordinary Drive root instead of the hidden app-data space, a fresh file created on every press of
 * the button, a green box for a response that proved nothing, and plaintext JSON shipped under an
 * "encrypted backup" label.
 */
class GoogleDriveSyncRequestTest {

    private val aesKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private fun foreignKey(): SecretKeySpec {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return SecretKeySpec(bytes, "AES")
    }

    // ---- upload metadata and the multipart shape -------------------------------------------

    @Test
    fun uploadMetadataDeclaresTheAppDataFolderParent() {
        val metadata = JsonParser.parseString(DriveBackupProtocol.metadataJson()).asJsonObject

        assertEquals(DriveBackupProtocol.BACKUP_FILE_NAME, metadata["name"].asString)
        assertEquals("application/octet-stream", metadata["mimeType"].asString)
        val parents = metadata["parents"].asJsonArray.map { it.asString }
        assertTrue("metadata must parent the file into the hidden app-data space",
            parents.contains(DriveBackupProtocol.APP_DATA_FOLDER))
        assertEquals(1, parents.size)
    }

    @Test
    fun relatedBodyPutsMetadataBeforeThePayloadBytes() {
        val metadata = DriveBackupProtocol.metadataJson()
        val payload = "ENVELOPE-BYTES-NOT-JSON".toByteArray(Charsets.UTF_8)
        val body = DriveBackupProtocol.relatedMultipartBody(metadata, payload)

        val contentType = body.contentType().toString()
        assertTrue(contentType.startsWith("multipart/related"))
        val separator = "--" + contentType.substringAfter("boundary=")

        val sink = Buffer()
        body.writeTo(sink)
        val text = sink.readUtf8()

        val first = text.indexOf(separator)
        val second = text.indexOf(separator, first + separator.length)
        val closing = text.indexOf(separator, second + separator.length)
        assertTrue("the body must be delimited by the boundary named in the Content-Type",
            first >= 0 && second > first && closing > second)

        val firstPart = text.substring(first + separator.length, second).lowercase()
        val secondPart = text.substring(second + separator.length, closing).lowercase()

        assertTrue("the first part is the JSON metadata", firstPart.contains("application/json"))
        assertTrue(firstPart.contains(metadata.lowercase()))
        assertFalse("the payload must not leak into the metadata part",
            firstPart.contains("envelope-bytes-not-json"))
        assertTrue("the second part is the sealed envelope", secondPart.contains("application/octet-stream"))
        assertTrue(secondPart.contains("envelope-bytes-not-json"))
    }

    @Test
    fun bodyIsMultipartRelatedAndNeverForm() {
        val body = DriveBackupProtocol.relatedMultipartBody(
            DriveBackupProtocol.metadataJson(),
            "x".toByteArray(Charsets.UTF_8),
        )
        val contentType = body.contentType().toString()

        assertNotEquals(FORM_CONTENT_TYPE, contentType)
        assertFalse(contentType.contains("form-data"))

        val sink = Buffer()
        body.writeTo(sink)
        val lower = sink.readUtf8().lowercase()
        assertFalse("Drive rejects multipart/form-data", lower.contains("form-data"))
        assertFalse("a related body carries no Content-Disposition at all",
            lower.contains("content-disposition"))
    }

    // ---- the listing scope -----------------------------------------------------------------

    @Test
    fun listUrlIsScopedToTheAppDataFolderSpace() {
        val url = DriveBackupProtocol.listFilesUrl()

        assertTrue("a listing without spaces=appDataFolder reads the user's My Drive",
            url.contains("?spaces=appDataFolder&"))
        assertTrue(url.startsWith(DriveBackupProtocol.FILES_BASE))
        assertTrue("the name filter must survive into the query", url.contains("name%20%3D%20%27"))
        assertTrue(url.contains(DriveBackupProtocol.percentEncode(DriveBackupProtocol.BACKUP_FILE_NAME)))
        assertTrue(url.contains(DriveBackupProtocol.percentEncode(DriveBackupProtocol.LEGACY_BACKUP_FILE_NAME)))
    }

    @Test
    fun percentEncodingEscapesWhatDriveQueriesNeed() {
        val encoded = DriveBackupProtocol.percentEncode("(name = 'a' or trashed = false) x y")

        assertTrue(encoded.contains("%27"))
        assertTrue(encoded.contains("%28"))
        assertTrue(encoded.contains("%20"))
        assertFalse("a plus is not a space inside a URI query", encoded.contains("+"))
        assertEquals("abc-._~", DriveBackupProtocol.percentEncode("abc-._~"))
    }

    @Test
    fun downloadUrlTargetsOneFileAsMedia() {
        val url = DriveBackupProtocol.downloadUrl("0B9p_1234-abc.fileId")

        assertEquals(
            "${DriveBackupProtocol.FILES_BASE}/0B9p_1234-abc.fileId?alt=media",
            url,
        )
        assertFalse("the media read is not the metadata endpoint", url == DriveBackupProtocol.FILES_BASE)
    }

    // ---- the upsert decision ---------------------------------------------------------------

    @Test
    fun aMissingIdPlansTheCreatePost() {
        val plan = DriveBackupProtocol.uploadPlan(null)

        assertEquals("POST", plan.method)
        assertEquals(DriveBackupProtocol.createUploadUrl(), plan.url)
        assertTrue(plan.createsNewFile)
        assertTrue(plan.url.contains("uploadType=multipart"))
    }

    @Test
    fun aBlankIdIsTreatedAsMissingRatherThanPatchingSlashNothing() {
        val plan = DriveBackupProtocol.uploadPlan("   ")

        assertEquals("POST", plan.method)
        assertTrue(plan.createsNewFile)
        assertFalse(plan.url.contains("files/?"))
    }

    @Test
    fun aFoundIdPlansAPatchOnExactlyThatFile() {
        val id = "1AbcD_-xyz.001"
        val plan = DriveBackupProtocol.uploadPlan(id)

        assertEquals("PATCH", plan.method)
        assertFalse(plan.createsNewFile)
        assertEquals(
            "${DriveBackupProtocol.UPLOAD_BASE}/$id?uploadType=multipart&fields=id%2Cname%2CmodifiedTime",
            plan.url,
        )
    }

    @Test
    fun repeatedBackupsReuseTheLegacyFileIdInsteadOfAddingAnotherFile() {
        val legacyListing = """{"files":[{"id":"OLD-1","name":"rialkhan_backup.json"}]}"""
        val id = DriveBackupProtocol.findBackupFileId(legacyListing)

        assertEquals("OLD-1", id)
        val plan = DriveBackupProtocol.uploadPlan(id)
        assertEquals("PATCH", plan.method)
        assertFalse("a second backup must replace the file, not duplicate it", plan.createsNewFile)
    }

    @Test
    fun theExactNameWinsOverALegacyNameAndNothingElseMatches() {
        val listing = """
            {"files":[
              {"id":"OLD-1","name":"rialkhan_backup.json"},
              {"id":"NEW-1","name":"rialkhan_backup.rkb"},
              {"id":"OTHER","name":"some_other_file.txt"}
            ]}
        """.trimIndent()

        assertEquals("NEW-1", DriveBackupProtocol.findBackupFileId(listing))
        assertNull(DriveBackupProtocol.findBackupFileId("""{"files":[{"id":"X","name":"notes.txt"}]}"""))
        assertNull("a Drive error body is not a backup listing", DriveBackupProtocol.findBackupFileId("""{"error":{}}"""))
        assertNull(DriveBackupProtocol.findBackupFileId(null))
        assertNull(DriveBackupProtocol.findBackupFileId(""))
    }

    // ---- no cloud success without a real 2xx -----------------------------------------------

    @Test
    fun twoXxWithAFileIdIsTheOnlyCloudSuccess() {
        val ok = DriveBackupProtocol.classifyUploadResponse(
            code = 200,
            responseBody = """{"id":"NEW-1","name":"rialkhan_backup.rkb"}""",
            fileName = DriveBackupProtocol.BACKUP_FILE_NAME,
            bytes = 4096L,
        )

        assertTrue(ok is SyncOutcome.Uploaded)
        ok as SyncOutcome.Uploaded
        assertEquals(DriveBackupProtocol.BACKUP_FILE_NAME, ok.fileName)
        assertEquals(4096L, ok.bytes)
    }

    /** A 2xx that named no stored file cannot be patched or restored later, so it is not success. */
    @Test
    fun twoXxWithoutAFileIdIsReportedAsFailure() {
        val outcome = DriveBackupProtocol.classifyUploadResponse(200, "{}", "rialkhan_backup.rkb", 12L)

        assertTrue(outcome is SyncOutcome.Failed)
        assertTrue((outcome as SyncOutcome.Failed).reasonFa.contains("شناسه"))
    }

    @Test
    fun noHttpCodeOutsideTwoXxCanEverProduceUploaded() {
        val body = """{"id":"NEW-1","name":"rialkhan_backup.rkb"}"""

        for (code in 100..599) {
            val outcome = DriveBackupProtocol.classifyUploadResponse(code, body, "rialkhan_backup.rkb", 10L)
            if (code in 200..299) {
                assertTrue("$code stored the file", outcome is SyncOutcome.Uploaded)
            } else {
                assertFalse("$code must never be shown as a cloud success", outcome is SyncOutcome.Uploaded)
                assertFalse("$code must never be shown as a restore", outcome is SyncOutcome.Restored)
                assertTrue("$code must be a failure", outcome is SyncOutcome.Failed)
            }
        }
    }

    @Test
    fun aRefusedTokenIsSpelledOutApartFromATransportRefusal() {
        val refused = DriveBackupProtocol.uploadRefusedFa(401)
        assertTrue(refused.contains("drive.appdata"))
        assertTrue("the wording may not leave a success implied", refused.contains("هیچ فایلی"))

        val server = DriveBackupProtocol.uploadRefusedFa(500)
        assertTrue(server.contains("500"))
        assertTrue(server.contains("هیچ فایلی"))
        assertNotEquals(refused, server)
        assertTrue(DriveBackupProtocol.listRefusedFa(403).contains("403"))
        assertTrue(DriveBackupProtocol.contentRefusedFa(404).contains("404"))
    }

    /**
     * T-38 — measured on the SM-A155F: Drive answered 403 twice while the app believed it held
     * `drive.appdata`, and the card told the user to go look at a scope that was not the problem.
     * Whatever Google writes in the body now goes into the sentence, and the scope is only named as
     * a possibility when Google said nothing.
     */
    @Test
    fun drivesOwnReasonIsQuotedInsteadOfTheAppGuessingOne() {
        val body = """{"error":{"code":403,"message":"User Activity is disabled for the account",""" +
            """"status":"USER_DISABLED","errors":[{"reason":"userDisabled"}]}}"""
        val reason = DriveBackupProtocol.googleErrorReason(body)
        assertTrue("got $reason", reason!!.contains("USER_DISABLED"))
        assertTrue(reason.contains("userDisabled"))
        assertTrue(reason.contains("User Activity is disabled"))

        val refused = DriveBackupProtocol.uploadRefusedFa(403, reason)
        assertTrue(refused.contains("User Activity is disabled"))
        assertTrue(
            "Google's own reason replaces the app's guess about the scope",
            !refused.contains("drive.appdata"),
        )

        assertTrue(DriveBackupProtocol.googleErrorReason("not json").let { it == null })
        assertTrue(DriveBackupProtocol.googleErrorReason(null) == null)
        assertTrue(DriveBackupProtocol.uploadRefusedFa(403).contains("drive.appdata"))
    }

    /**
     * T-38 — Drive answers 403 `fieldNotWritable` when an update re-declares `parents`, which is what
     * made the second push of the same receipt picture fail forever. The folder is decided at
     * creation; an update must not name it.
     */
    @Test
    fun parentsIsSentOnlyWhenTheFileIsBeingCreated() {
        val created = DriveBackupProtocol.metadataJson("receipt_3.jpg", createsNewFile = true)
        val updated = DriveBackupProtocol.metadataJson("receipt_3.jpg", createsNewFile = false)
        assertTrue(created.contains("\"parents\""))
        assertTrue(created.contains("appDataFolder"))
        assertTrue("an update may not write parents: $updated", !updated.contains("parents"))
        assertTrue(updated.contains("receipt_3.jpg"))
    }

    /** The outcome when the platform never granted a token: skipped, never green. */
    @Test
    fun aMissingTokenIsSkippedAndNeverASuccessOrACloudWrite() {
        val outcome = DriveBackupProtocol.noTokenOutcome()

        assertTrue(outcome is SyncOutcome.Skipped)
        assertFalse(outcome is SyncOutcome.Uploaded)
        assertFalse(outcome is SyncOutcome.Restored)
        assertFalse(outcome is SyncOutcome.LocalFileWritten)
        assertFalse(outcome is SyncOutcome.Failed)
        assertTrue((outcome as SyncOutcome.Skipped).reasonFa.contains("توکن"))
    }

    /** A local write is its own type, so no renderer can fold it into the cloud wording. */
    @Test
    fun localWriteAndCloudUploadAreDistinctOutcomeTypes() {
        val local: SyncOutcome = SyncOutcome.LocalFileWritten("/data/user/0/com.rialkhan.app/files/backups/f.rkb")
        val cloud: SyncOutcome = SyncOutcome.Uploaded("rialkhan_backup.rkb", 128L)

        assertFalse(local is SyncOutcome.Uploaded)
        assertFalse(cloud is SyncOutcome.LocalFileWritten)
        assertTrue(local is SyncOutcome.LocalFileWritten)
        assertFalse(cloud is SyncOutcome.Failed)
    }

    // ---- the payload seal ------------------------------------------------------------------

    @Test
    fun sealRoundTripRecoversTheExactPlaintext() {
        val plain = """{"schemaVersion":1,"history":[{"rawAmount":"125000"}]}"""
            .toByteArray(Charsets.UTF_8)
        val envelope = BackupEnvelopeCodec.seal(aesKey, plain)

        assertTrue("the envelope must advertise itself as sealed", BackupEnvelopeCodec.isSealed(envelope))
        assertFalse("the ciphertext must not carry the plaintext rows",
            String(envelope, Charsets.ISO_8859_1).contains("125000"))
        assertArrayEquals(plain, BackupEnvelopeCodec.open(aesKey, envelope))
    }

    @Test
    fun envelopeHeaderIsRkbVersionOneFollowedByAFreshIv() {
        val envelope = BackupEnvelopeCodec.seal(aesKey, ByteArray(0))

        assertArrayEquals(
            byteArrayOf('R'.code.toByte(), 'K'.code.toByte(), 'B'.code.toByte(), 1),
            envelope.copyOfRange(0, 4),
        )
        assertEquals(4 + BackupEnvelopeCodec.IV_LENGTH + BackupEnvelopeCodec.TAG_LENGTH_BITS / 8, envelope.size)
        assertArrayEquals(ByteArray(0), BackupEnvelopeCodec.open(aesKey, envelope))
    }

    @Test
    fun twoSealsOfTheSameBytesDifferBecauseTheIvIsFresh() {
        val plain = "same rows".toByteArray(Charsets.UTF_8)
        val first = BackupEnvelopeCodec.seal(aesKey, plain)
        val second = BackupEnvelopeCodec.seal(aesKey, plain)

        assertFalse("a reused IV would weaken AES-GCM", first.contentEquals(second))
        assertArrayEquals(plain, BackupEnvelopeCodec.open(aesKey, first))
        assertArrayEquals(plain, BackupEnvelopeCodec.open(aesKey, second))
    }

    @Test
    fun anotherKeyCannotOpenTheEnvelope() {
        val envelope = BackupEnvelopeCodec.seal(aesKey, "rows".toByteArray(Charsets.UTF_8))
        val result = runCatching { BackupEnvelopeCodec.open(foreignKey(), envelope) }

        assertTrue("AES-GCM has to refuse a foreign key", result.isFailure)
    }

    @Test
    fun tamperingIsRejectedEitherInTheTagOrInTheHeader() {
        val envelope = BackupEnvelopeCodec.seal(aesKey, "rows".toByteArray(Charsets.UTF_8))

        val flippedBody = envelope.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        assertTrue("a changed ciphertext byte must not decrypt",
            runCatching { BackupEnvelopeCodec.open(aesKey, flippedBody) }.isFailure)

        val flippedHeader = envelope.copyOf().also { it[1] = (it[1] + 1).toByte() }
        assertFalse("a changed header is no longer a backup envelope", BackupEnvelopeCodec.isSealed(flippedHeader))
        assertTrue(runCatching { BackupEnvelopeCodec.open(aesKey, flippedHeader) }.isFailure)
    }

    @Test
    fun plaintextFromAnEarlierBuildIsRecognisedAsUnsealed() {
        val legacy = """{"schemaVersion":1,"history":[]}""".toByteArray(Charsets.UTF_8)
        assertFalse(BackupEnvelopeCodec.isSealed(legacy))
        assertTrue(BackupEnvelopeCodec.looksLikeLegacyJson(legacy))

        val sealed = BackupEnvelopeCodec.seal(aesKey, legacy)
        assertTrue(BackupEnvelopeCodec.isSealed(sealed))
        assertFalse(BackupEnvelopeCodec.looksLikeLegacyJson(sealed))

        assertFalse(BackupEnvelopeCodec.isSealed(ByteArray(0)))
        assertFalse(BackupEnvelopeCodec.looksLikeLegacyJson(ByteArray(0)))
    }

    @Test
    fun openRefusesBytesThatAreNotAnEnvelope() {
        val result = runCatching { BackupEnvelopeCodec.open(aesKey, "not an envelope".toByteArray(Charsets.UTF_8)) }

        assertTrue(result.exceptionOrNull() is IOException)
    }

    /** The whole document the app ships: the financial rows survive the seal and reparse. */
    @Test
    fun aWholeBackupPayloadSurvivesTheSealAndReparses() {
        val payload = BackupPayload(
            exportedAtEpochMs = 1_700_000_000_000L,
            history = listOf(
                HistoryItemEntity(
                    id = 7L,
                    rawAmount = "125000",
                    rialAmount = 125_000L,
                    tomanAmount = 12_500L,
                    tomanWords = "davazdah hezar o panad hezar toman",
                    timestamp = 1_700_000_000_000L,
                    type = HistoryItemEntity.TYPE_SCAN,
                    receiptType = HistoryItemEntity.RECEIPT_TYPE_RECEIPT,
                    notes = null,
                ),
            ),
            chat = listOf(
                ChatMessageEntity(
                    id = 2L,
                    role = ChatMessageEntity.ROLE_USER,
                    messageText = "how much is 125000 rial in toman",
                    timestamp = 1_700_000_000_001L,
                    referencedAmount = 125_000L,
                ),
            ),
        )
        val gson = Gson()
        val envelope = BackupEnvelopeCodec.seal(aesKey, gson.toJson(payload).toByteArray(Charsets.UTF_8))
        val restored = gson.fromJson(
            String(BackupEnvelopeCodec.open(aesKey, envelope), Charsets.UTF_8),
            BackupPayload::class.java,
        )

        assertEquals(BackupPayload.CURRENT_SCHEMA, restored.schemaVersion)
        assertEquals(payload.exportedAtEpochMs, restored.exportedAtEpochMs)
        assertEquals(payload.appVersion, restored.appVersion)
        assertEquals(payload.history, restored.history)
        assertEquals(payload.chat, restored.chat)
    }

    @Test
    fun theCodecDoesNotAssumeAKeyLength() {
        val shortKey = SecretKeySpec(ByteArray(16) { (it % 7).toByte() }, "AES")
        val plain = "rows".toByteArray(Charsets.UTF_8)

        assertArrayEquals(plain, BackupEnvelopeCodec.open(shortKey, BackupEnvelopeCodec.seal(shortKey, plain)))
    }

    private companion object {
        /** `MultipartBody.FORM` is the type the old code used; it must never reach Drive. */
        const val FORM_CONTENT_TYPE = "multipart/form-data"
    }
}
