package com.rialkhan.app.auth

import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/** The hidden-app-data file holding the account's own data key, beside the backup it unlocks. */
const val CLOUD_KEY_FILE_NAME = "rialkhan_key.rkk"

/**
 * The AES-256 key that travels with the *account* instead of the handset.
 *
 * [BackupDeviceKey]'s key is non-exportable Keystore material, which is why a Drive copy made on
 * one phone honestly refuses to open on another. A key written into the user's own appDataFolder
 * can be read back by any device that holds a token for the same account, so a second phone needs
 * no password. The trade-off is real and deliberate: the account is now the secret, so the key's
 * only protection is the `drive.appdata` scope.
 *
 * Pure `javax.crypto` plus [Rfc4648Base64]: no `android.*`, so the whole key path runs in a plain
 * JVM test.
 */
object CloudDataKey {

    const val KEY_BITS = 256
    private const val KEY_BYTES = KEY_BITS / 8

    /**
     * A fresh software key, deliberately *not* from `AndroidKeyStore`: a Keystore key has no
     * readable `encoded` form, and a key that cannot be written to Drive cannot be carried.
     */
    fun generate(): SecretKey = KeyGenerator.getInstance(ALGORITHM).apply { init(KEY_BITS) }.generateKey()

    fun toBase64String(key: SecretKey): String = Rfc4648Base64.encode(key.encoded)

    /**
     * null when [text] is not a base64 256-bit key.
     *
     * Callers treat null as a failure to report, never as a licence to [generate]: silently
     * replacing a key the account already holds orphans every backup sealed with the old one.
     */
    fun fromBase64String(text: String): SecretKey? {
        val bytes = Rfc4648Base64.decode(text) ?: return null
        if (bytes.size != KEY_BYTES) return null
        return SecretKeySpec(bytes, ALGORITHM)
    }

    private const val ALGORITHM = "AES"
}

/**
 * Reads and writes the *body* of the key document.
 *
 * The body is the base64 key and nothing else — no JSON, no header — so a truncated file or a
 * hand-edited one shows up as [decode] returning null rather than as a half-parsed key.
 */
object CloudKeyCodec {

    /** The bytes to upload as the whole file body for [keyString]. */
    fun encode(keyString: String): ByteArray = keyString.trim().toByteArray(Charsets.UTF_8)

    /** The key string inside a fetched body, or null when the body is not a key document. */
    fun decode(bytes: ByteArray): String? {
        val text = bytes.toString(Charsets.UTF_8).trim()
        if (text.isEmpty()) return null
        return if (CloudDataKey.fromBase64String(text) == null) null else text
    }

    /** Cheap "is this even our file?" test, used before spending a decrypt attempt on a candidate. */
    fun looksLikeKeyDocument(bytes: ByteArray): Boolean = decode(bytes) != null
}

/**
 * What one read of the account's key document means. Deliberately OkHttp-free: a later lane does
 * the HTTP and hands the bytes here, so the dangerous decision stays unit-testable.
 *
 * [KeyResult.NeedsCreate] is the only branch that may mint a key. [KeyResult.Corrupt] means a file
 * is there and this app cannot read it; making a new key in that branch would overwrite it and
 * leave every existing backup permanently unopenable.
 */
sealed class KeyResult {

    /** The account's key, parsed from its own document. */
    data class Ready(val key: SecretKey) : KeyResult()

    /** No key document in the account yet, so one may be created and uploaded. */
    object NeedsCreate : KeyResult()

    /** A body exists but is not a key. Surface [reasonFa]; write nothing, generate nothing. */
    data class Corrupt(val reasonFa: String) : KeyResult()
}

/** Chooses between using, creating and refusing the account's data key. Performs no I/O. */
object DriveKeyRing {

    /**
     * The whole decision, given the key document the caller already fetched — null meaning the
     * listing held no such file.
     */
    fun classify(existingKeyBytes: ByteArray?): KeyResult {
        if (existingKeyBytes == null) return KeyResult.NeedsCreate
        val keyString = CloudKeyCodec.decode(existingKeyBytes)
        val key = keyString?.let { CloudDataKey.fromBase64String(it) }
        return if (key == null) KeyResult.Corrupt(CORRUPT_KEY_DOCUMENT_FA) else KeyResult.Ready(key)
    }

    /** The shape the cloud lane calls with the bytes it already has in hand. */
    suspend fun cloudKey(existingKeyBytes: ByteArray?): KeyResult = classify(existingKeyBytes)

    /**
     * The same decision with the read injected, so no HTTP reaches this file. Named apart from
     * [cloudKey] rather than overloaded: `cloudKey(null)` would be ambiguous between a nullable
     * byte array and a nullable suspend lambda.
     */
    suspend fun cloudKeyFrom(fetchExisting: suspend () -> ByteArray?): KeyResult = classify(fetchExisting())

    /** Mints the key for a [KeyResult.NeedsCreate] account. Never call it for [KeyResult.Corrupt]. */
    fun createFresh(): KeyResult.Ready = KeyResult.Ready(CloudDataKey.generate())

    private const val CORRUPT_KEY_DOCUMENT_FA =
        "فایل کلید این حساب در گوگل درایو خوانده نشد؛ برای اینکه پشتیبان‌های پیشین باز بمانند " +
            "کلید تازه‌ای ساخته نشد و هیچ فایلی در درایو عوض نشد. اگر این فایل را خودتان " +
            "دست‌کاری کرده‌اید، نسخهٔ پیشین آن را بازگردانی کنید."
}

/**
 * RFC 4648 standard base64, hand-rolled.
 *
 * `java.util.Base64` needs API 26 and this app supports API 24, and `android.util.Base64` would
 * make the key path untestable without a device or a Robolectric sandbox. A strict 40-line codec
 * keeps the seal-and-carry logic on the JVM. Strictness matters here: [decode] answers null for a
 * single bad character instead of doing what Android's decoder does and skipping it silently,
 * because a forgiving decoder turns a damaged key document into a wrong key.
 *
 * `internal`, not private, so the JVM test can cross-check every input length against the JDK's
 * encoder without the production path ever depending on that JDK class.
 */
internal object Rfc4648Base64 {

    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    // Indexed by character, so the table has to reach 'z' (122), not just the 64 alphabet entries.
    private val VALUE = IntArray(128) { -1 }.also { table ->
        ALPHABET.forEachIndexed { index, char -> table[char.code] = index }
    }

    fun encode(bytes: ByteArray): String {
        val out = StringBuilder((bytes.size + 2) / 3 * 4)
        var index = 0
        while (index + 3 <= bytes.size) {
            val chunk = ((bytes[index].toInt() and 0xFF) shl 16) or
                ((bytes[index + 1].toInt() and 0xFF) shl 8) or
                (bytes[index + 2].toInt() and 0xFF)
            out.append(ALPHABET[(chunk shr 18) and 63])
                .append(ALPHABET[(chunk shr 12) and 63])
                .append(ALPHABET[(chunk shr 6) and 63])
                .append(ALPHABET[chunk and 63])
            index += 3
        }
        when (bytes.size - index) {
            1 -> {
                val rest = bytes[index].toInt() and 0xFF
                out.append(ALPHABET[rest shr 2])
                    .append(ALPHABET[(rest shl 4) and 63])
                    .append("==")
            }

            2 -> {
                val rest = ((bytes[index].toInt() and 0xFF) shl 8) or (bytes[index + 1].toInt() and 0xFF)
                out.append(ALPHABET[rest shr 10])
                    .append(ALPHABET[(rest shr 4) and 63])
                    .append(ALPHABET[(rest shl 2) and 63])
                    .append('=')
            }
        }
        return out.toString()
    }

    /** null unless [text] is canonical padded-or-unpadded base64 of a whole number of groups. */
    fun decode(text: String): ByteArray? {
        if (text.isEmpty() || text.length % 4 != 0) return null
        val padding = when {
            text.endsWith("==") -> 2
            text.endsWith("=") -> 1
            else -> 0
        }
        val out = ByteArray(text.length / 4 * 3 - padding)
        var written = 0
        var buffer = 0
        var bits = 0
        for (position in 0 until text.length - padding) {
            val code = text[position].code
            val value = if (code in VALUE.indices) VALUE[code] else -1
            if (value < 0) return null
            buffer = (buffer shl 6) or value
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out[written++] = ((buffer shr bits) and 0xFF).toByte()
                buffer = buffer and ((1 shl bits) - 1)
            }
        }
        // Leftover bits must be zero padding: "AB==" and "AC==" are the same byte only if the
        // encoder wrote them, and a document that says otherwise did not come from this app.
        return if (written == out.size && buffer == 0) out else null
    }
}
