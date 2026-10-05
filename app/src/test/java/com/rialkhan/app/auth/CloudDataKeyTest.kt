package com.rialkhan.app.auth

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import javax.crypto.SecretKey

/**
 * The account-carried key on its own, with no Android runtime: what a key document is, and — the
 * rule that protects the user's history — what refuses to be one.
 *
 * Every rejection here is asserted as null, never as "so generate another". A key document this app
 * misreads is recoverable by the user; a key this app silently replaced is not, because every
 * backup already in the account was sealed with the one that is gone.
 */
class CloudDataKeyTest {

    private fun randomBytes(size: Int): ByteArray = ByteArray(size).also { SecureRandom().nextBytes(it) }

    @Test
    fun aFreshKeyIsA256BitAesKeyAndEachOneIsDifferent() {
        val key = CloudDataKey.generate()

        assertEquals("AES", key.algorithm)
        assertEquals(32, key.encoded.size)
        assertEquals(CloudDataKey.KEY_BITS, key.encoded.size * 8)
        assertNotEquals(
            CloudDataKey.toBase64String(key),
            CloudDataKey.toBase64String(CloudDataKey.generate()),
        )
    }

    @Test
    fun aKeySurvivesTheBase64TripTheDocumentMakes() {
        val key = CloudDataKey.generate()
        val restored = CloudDataKey.fromBase64String(CloudDataKey.toBase64String(key))

        assertTrue("a valid key must read back, or the second phone cannot open its own backup",
            restored != null)
        restored as SecretKey
        assertArrayEquals(key.encoded, restored.encoded)
        assertEquals("AES", restored.algorithm)
    }

    @Test
    fun aKeyDocumentRoundTripsThroughFileBytes() {
        val key = CloudDataKey.generate()
        val body = CloudKeyCodec.encode(CloudDataKey.toBase64String(key))
        val text = CloudKeyCodec.decode(body)

        assertTrue("a well-formed body must decode", text != null)
        assertEquals(CloudDataKey.toBase64String(key), text)
        assertTrue(CloudKeyCodec.looksLikeKeyDocument(body))
        assertArrayEquals(key.encoded, CloudDataKey.fromBase64String(text as String)?.encoded)
    }

    /** Drive text files pick up a trailing newline; a body that is otherwise valid stays valid. */
    @Test
    fun surroundingWhitespaceIsNotCorruption() {
        val key = CloudDataKey.generate()
        val padded = (CloudDataKey.toBase64String(key) + "\n").toByteArray(Charsets.UTF_8)

        assertTrue(CloudKeyCodec.looksLikeKeyDocument(padded))
        assertArrayEquals(
            key.encoded,
            CloudDataKey.fromBase64String(CloudKeyCodec.decode(padded) as String)?.encoded,
        )
    }

    @Test
    fun theKeyStringIsExactlyFortyFourBase64Characters() {
        val text = CloudDataKey.toBase64String(CloudDataKey.generate())

        assertEquals(44, text.length)
        assertEquals("a 256-bit key needs one pad character", '=', text.last())
        assertFalse("no line breaks: the body is one line", text.contains('\n'))
    }

    /**
     * Cross-check of the hand-rolled codec against the JDK's, which minSdk 24 cannot ship to. If
     * these two disagree, every key document in every account is unreadable, so it is worth a test
     * rather than a reading.
     */
    @Test
    fun theCodecAgreesWithTheJdkForEveryInputLength() {
        for (size in 1..48) {
            val bytes = randomBytes(size)
            val mine = Rfc4648Base64.encode(bytes)

            assertEquals("length $size", java.util.Base64.getEncoder().encodeToString(bytes), mine)
            assertArrayEquals("length $size must read back", bytes, Rfc4648Base64.decode(mine))
        }
    }

    @Test
    fun aShortOrLongKeyIsRejectedRatherThanTruncatedIntoPlace() {
        val encoder = java.util.Base64.getEncoder()

        assertNull("128-bit is not this app's cloud key",
            CloudDataKey.fromBase64String(encoder.encodeToString(randomBytes(16))))
        assertNull("192-bit is not either",
            CloudDataKey.fromBase64String(encoder.encodeToString(randomBytes(24))))
        assertNull("512-bit is not either",
            CloudDataKey.fromBase64String(encoder.encodeToString(randomBytes(64))))
        assertNull("base64 of nothing is still not a key",
            CloudDataKey.fromBase64String(encoder.encodeToString(ByteArray(0))))
        assertNull("an empty string is not a key", CloudDataKey.fromBase64String(""))
    }

    @Test
    fun nonBase64TextIsRejectedOutOfHand() {
        listOf("not-a-key!!", "   ", "!!!!", "====", "AB=A", "A", "AB", "ABC", "the quick brown fox")
            .forEach { text ->
                assertNull("'$text' is not a key", CloudDataKey.fromBase64String(text))
                assertNull("'$text' does not decode", Rfc4648Base64.decode(text))
            }
    }

    /**
     * The named case the design turns on: eleven printable characters, padded by hand into a
     * four-character group, which is what a mended key document looks like at a glance. It must
     * produce no key material at all.
     */
    @Test
    fun notAKeyDoesNotBecomeAUsableKey() {
        val text = "not-a-key!!"
        val body = text.toByteArray(Charsets.UTF_8)

        assertEquals(11, text.length)
        assertNull(CloudDataKey.fromBase64String(text))
        assertNull("no bytes may come back for it", Rfc4648Base64.decode(text))
        assertNull("padded by hand is still not a key", Rfc4648Base64.decode(text.padEnd(12, '=')))
        assertNull("the file body holding it is not a key document either", CloudKeyCodec.decode(body))
        assertFalse(CloudKeyCodec.looksLikeKeyDocument(body))
    }

    @Test
    fun aBackupEnvelopeIsNotAKeyDocument() {
        val envelope = BackupEnvelopeCodec.seal(CloudDataKey.generate(), "{}".toByteArray(Charsets.UTF_8))

        assertFalse(CloudKeyCodec.looksLikeKeyDocument(envelope))
        assertFalse(CloudKeyCodec.looksLikeKeyDocument(ByteArray(0)))
        assertFalse("plain JSON rows are a legacy backup, not a key",
            CloudKeyCodec.looksLikeKeyDocument("""{"schemaVersion":1}""".toByteArray(Charsets.UTF_8)))
    }

    /**
     * base64 carries no checksum, so one edited character can still decode into a full 32 bytes.
     * That is why the seal — not this codec — is the last judge of a key, and why a hand-mended
     * key document silently yields a key that opens nothing.
     */
    @Test
    fun aMangledCharacterIsRefusedOrYieldsADifferentKeyAndNeverThisOne() {
        val key = CloudDataKey.generate()
        val text = CloudDataKey.toBase64String(key)
        val flipped = text.replaceRange(5, 6, if (text[5] == 'A') "B" else "A")

        assertNotEquals(key.encoded.toList(), CloudDataKey.fromBase64String(flipped)?.encoded?.toList())
    }
}
