package com.rialkhan.app.util

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.Immutable
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Outcome of validating a user-supplied Gemini key, with a Persian explanation to show as-is. */
@Immutable
sealed class ApiKeyValidation {
    object Empty : ApiKeyValidation()
    object Valid : ApiKeyValidation()
    data class Invalid(val reasonFa: String) : ApiKeyValidation()
}

/**
 * TASKS.md §6.1 — the API key format rule, kept free of Android types so a plain JVM unit
 * test can assert it. A Gemini web-browser/API key is `AIza` followed by 35 base64url characters.
 */
object GeminiKeyFormat {
    const val PREFIX = "AIza"

    private val SHAPE = Regex("AIza[-_A-Za-z0-9]{35}")

    fun validate(raw: String?): ApiKeyValidation {
        val key = raw?.trim().orEmpty()
        if (key.isEmpty()) return ApiKeyValidation.Empty
        if (!key.startsWith(PREFIX)) {
            return ApiKeyValidation.Invalid("کلید معتبر جمنای باید با «$PREFIX» آغاز شود.")
        }
        if (key.contains(' ') || key.contains('\n')) {
            return ApiKeyValidation.Invalid("کلید نباید فاصله یا خط جدید داشته باشد.")
        }
        if (!SHAPE.matches(key)) {
            return ApiKeyValidation.Invalid("طول کلید نادرست است؛ کلیدهای جمنای «$PREFIX» به‌همراه ۳۵ نویسه هستند.")
        }
        return ApiKeyValidation.Valid
    }

    /** `AIza…Kx9` — safe to render in a header or log. */
    fun mask(key: String?): String {
        val trimmed = key?.trim().orEmpty()
        if (trimmed.length <= 8) return if (trimmed.isEmpty()) "" else "••••"
        return trimmed.take(4) + "…" + trimmed.takeLast(4)
    }
}

/**
 * SPEC.md §1 — the user's own Gemini key, stored encrypted at rest.
 *
 * `SharedPreferences` alone would leave the key readable to any root/backup inspection, so the
 * value is sealed with a device-bound AES-GCM key from the Android Keystore. Devices without a
 * usable keystore (a rooted kit, API 23 emulator without gms) fall back to private prefs rather
 * than failing the screen, and record that fact in [isPlaintextFallback].
 */
class UserApiKeyManager(context: Context) {

    private val appContext = context.applicationContext
    private val store = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var isPlaintextFallback: Boolean = false
        private set

    init {
        isPlaintextFallback = store.getBoolean(KEY_FALLBACK_FLAG, false)
    }

    fun saveKey(key: String?) {
        val trimmed = key?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            clear()
            return
        }
        val encrypted = runCatching { SealedApiKeyStore.encrypt(trimmed) }
        val editor = store.edit()
        if (encrypted.isSuccess) {
            editor.putString(KEY_ENCRYPTED, encrypted.getOrNull())
            editor.remove(KEY_PLAINTEXT)
            editor.putBoolean(KEY_FALLBACK_FLAG, false)
            isPlaintextFallback = false
        } else {
            // Never lose the key the user typed just because the keystore is unavailable.
            editor.putString(KEY_PLAINTEXT, trimmed)
            editor.remove(KEY_ENCRYPTED)
            editor.putBoolean(KEY_FALLBACK_FLAG, true)
            isPlaintextFallback = true
        }
        editor.apply()
    }

    fun readKey(): String {
        val sealed = store.getString(KEY_ENCRYPTED, null)
        if (sealed != null) {
            runCatching { SealedApiKeyStore.decrypt(sealed) }.getOrNull()?.let { return it }
            // A keystore key that was wiped or rotated cannot recover the blob; do not loop on it.
            store.edit().remove(KEY_ENCRYPTED).apply()
        }
        return store.getString(KEY_PLAINTEXT, "").orEmpty()
    }

    fun hasKey(): Boolean = readKey().isNotEmpty()

    fun clear() {
        store.edit().remove(KEY_ENCRYPTED).remove(KEY_PLAINTEXT).remove(KEY_FALLBACK_FLAG).apply()
        isPlaintextFallback = false
    }

    @VisibleForTesting
    internal fun rawStoredValue(): String? = store.getString(KEY_ENCRYPTED, null)

    private companion object {
        const val PREFS_NAME = "rialkhan_api_key"
        const val KEY_ENCRYPTED = "gemini_key_sealed"
        const val KEY_PLAINTEXT = "gemini_key_plain"
        const val KEY_FALLBACK_FLAG = "gemini_key_fallback"
    }
}

/** AES-GCM sealing with a non-exportable Keystore key; IV travels with the ciphertext. */
object SealedApiKeyStore {

    private const val ANDROID_KEY_STORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "rialkhan_gemini_key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val TAG_LENGTH_BITS = 128

    fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, obtainKey())
        val iv = cipher.iv
        val cipherText = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv + cipherText, Base64.NO_WRAP)
    }

    fun decode(sealed: String): Pair<ByteArray, ByteArray> {
        val bytes = Base64.decode(sealed, Base64.NO_WRAP)
        // GCM IVs from the Android Keystore are always 12 bytes.
        check(bytes.size > 12) { "sealed key is truncated" }
        return bytes.copyOfRange(0, 12) to bytes.copyOfRange(12, bytes.size)
    }

    fun decrypt(sealed: String): String {
        val (iv, cipherText) = decode(sealed)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            obtainKey(),
            GCMParameterSpec(TAG_LENGTH_BITS, iv),
        )
        return String(cipher.doFinal(cipherText), Charsets.UTF_8)
    }

    private fun obtainKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }
}
