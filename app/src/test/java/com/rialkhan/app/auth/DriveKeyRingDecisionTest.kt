package com.rialkhan.app.auth

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.AEADBadTagException
import javax.crypto.SecretKey

/**
 * The one decision that decides whether the user keeps their history: what a read of the account's
 * key document means, and what may be built from it.
 *
 * [KeyResult.NeedsCreate] is the only branch allowed to mint a key. The corrupt branch is asserted
 * as *not* Ready and *not* NeedsCreate on purpose — those two are exactly the shapes a caller would
 * mistake for "make a new one", and a new key written over the account's real one leaves every
 * backup already in Drive permanently unopenable.
 */
class DriveKeyRingDecisionTest {

    private val accountKey = CloudDataKey.generate()
    private val document: ByteArray = CloudKeyCodec.encode(CloudDataKey.toBase64String(accountKey))

    @Test
    fun noDocumentAtAllIsTheOnlyBranchThatMayCreateAKey() {
        val result = DriveKeyRing.classify(null)

        assertTrue(result is KeyResult.NeedsCreate)
        assertFalse("an absent file is not a corruption", result is KeyResult.Corrupt)
        assertFalse(result is KeyResult.Ready)
    }

    @Test
    fun aRealDocumentReadsBackTheKeyThatSealedTheBackup() {
        val result = DriveKeyRing.classify(document)
        val other = DriveKeyRing.classify(null)

        assertTrue("a real document is Ready, and Ready is not the create branch",
            result is KeyResult.Ready && other is KeyResult.NeedsCreate)
        val ready = result as KeyResult.Ready
        assertArrayEquals(accountKey.encoded, ready.key.encoded)
        assertEquals("AES", ready.key.algorithm)
    }

    @Test
    fun garbageIsCorruptionAndNeverSomethingToReplace() {
        val garbage = listOf(
            "not-a-key!!".toByteArray(Charsets.UTF_8),
            """{"schemaVersion":1,"history":[]}""".toByteArray(Charsets.UTF_8),
            ByteArray(1) { (it - 1).toByte() },
            CLOUD_KEY_FILE_NAME.toByteArray(Charsets.UTF_8),
            ByteArray(44) { '!'.code.toByte() },
            "rialkhan_key.rkk".toByteArray(Charsets.UTF_8),
            // A real document with one byte dropped: still bytes, still not a key.
            document.copyOf(document.size - 1),
        )

        for (body in garbage) {
            val result = DriveKeyRing.classify(body)
            assertTrue("a body this app did not write must be corruption", result is KeyResult.Corrupt)
            assertFalse("Ready here would be a silently wrong key", result is KeyResult.Ready)
            assertFalse("NeedsCreate here would overwrite the account's real key",
                result is KeyResult.NeedsCreate)
        }
    }

    /** An empty file is a file: it exists, so the safe answer is a refusal, not a fresh key. */
    @Test
    fun anEmptyBodyIsCorruptionNotAnAbsentFile() {
        val result = DriveKeyRing.classify(ByteArray(0))

        assertTrue(result is KeyResult.Corrupt)
        assertFalse(result is KeyResult.NeedsCreate)
        assertFalse(result is KeyResult.Ready)
    }

    @Test
    fun aKeyOfTheWrongLengthIsCorruptionNotAKeyToUseAnyway() {
        val tooShort = CloudKeyCodec.encode(java.util.Base64.getEncoder().encodeToString(ByteArray(16)))

        val result = DriveKeyRing.classify(tooShort)

        assertTrue("a 128-bit body is not this app's 256-bit key", result is KeyResult.Corrupt)
        assertFalse(result is KeyResult.Ready)
    }

    @Test
    fun theCorruptBranchCarriesCopyThatSaysNothingWasWritten() {
        val result = DriveKeyRing.classify("not-a-key!!".toByteArray(Charsets.UTF_8))

        val corrupt = result as KeyResult.Corrupt
        assertTrue(corrupt.reasonFa.contains("کلید"))
        assertTrue(corrupt.reasonFa.contains("درایو"))
        assertTrue("the user has to be told no new key was made: ${corrupt.reasonFa}",
            corrupt.reasonFa.contains("کلید تازه‌ای ساخته نشد"))
        assertTrue(corrupt.reasonFa.contains("عوض نشد"))
    }

    @Test
    fun theSuspendShapesAnswerTheSameWayThePlainOneDoes() = runBlocking {
        assertTrue(DriveKeyRing.cloudKey(null) is KeyResult.NeedsCreate)
        assertTrue(DriveKeyRing.cloudKey(document) is KeyResult.Ready)
        assertTrue(DriveKeyRing.cloudKey(ByteArray(3)) is KeyResult.Corrupt)

        assertTrue("the injected read is what gets classified",
            DriveKeyRing.cloudKeyFrom { document } is KeyResult.Ready)
        assertTrue(DriveKeyRing.cloudKeyFrom { null } is KeyResult.NeedsCreate)
        assertTrue(DriveKeyRing.cloudKeyFrom { "no".toByteArray(Charsets.UTF_8) } is KeyResult.Corrupt)
    }

    /**
     * The loss this all exists to prevent, shown with bytes: the backup opens with the key the
     * account holds, and a freshly minted one — what a careless corrupt branch would produce — is
     * refused by the seal.
     */
    @Test
    fun replacingACorruptReadWouldOrphanEveryBackupAlreadyInDrive() {
        val plain = """{"schemaVersion":1,"history":[{"rawAmount":"125000"}]}""".toByteArray(Charsets.UTF_8)
        val envelope = BackupEnvelopeCodec.seal(accountKey, plain)

        assertArrayEquals("the account key is the one that opens the copy",
            plain, BackupEnvelopeCodec.open(accountKey, envelope))

        val fresh: SecretKey = DriveKeyRing.createFresh().key
        val attempt = runCatching { BackupEnvelopeCodec.open(fresh, envelope) }

        assertTrue("a regenerated key must not open the old backup", attempt.isFailure)
        assertTrue("the seal itself is the judge", attempt.exceptionOrNull() is AEADBadTagException)
        assertNotEquals(fresh.encoded.toList(), accountKey.encoded.toList())
    }

    @Test
    fun aFreshKeyIsCarriableSoASecondPhoneCanReadIt() {
        val created = DriveKeyRing.createFresh()
        val body = CloudKeyCodec.encode(CloudDataKey.toBase64String(created.key))

        assertTrue("what this device made, another must be able to open",
            DriveKeyRing.classify(body) is KeyResult.Ready)
        assertArrayEquals(
            created.key.encoded,
            (DriveKeyRing.classify(body) as KeyResult.Ready).key.encoded,
        )
    }
}
