package com.rialkhan.app.util

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.Immutable
import com.rialkhan.app.BuildConfig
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
 * test can assert it. Two shapes are valid: the long-standing `AIza` + 35 base64url characters,
 * and the newer Google AI Studio keys that begin with `AQ`, carry a dotted body and run
 * 40–53 characters. Google rotated the format, so rejecting the second shape locks out real keys.
 */
object GeminiKeyFormat {
    const val PREFIX = "AIza"
    const val MODERN_PREFIX = "AQ"

    /** `AIza` + 35 = 39. */
    const val CLASSIC_LENGTH = 39

    const val MODERN_MIN_LENGTH = 40
    const val MODERN_MAX_LENGTH = 53

    private val CLASSIC_SHAPE = Regex("AIza[-_A-Za-z0-9]{35}")

    // At least one dot is mandatory, otherwise a plain `AQaaaa…` run would pass as a new-style key.
    private val MODERN_SHAPE = Regex("AQ[-_A-Za-z0-9]*(?:\\.[-_A-Za-z0-9]+)+")

    fun validate(raw: String?): ApiKeyValidation {
        val key = raw?.trim().orEmpty()
        if (key.isEmpty()) return ApiKeyValidation.Empty
        if (key.any { it.isWhitespace() }) {
            return ApiKeyValidation.Invalid("کلید نباید فاصله یا خط جدید داشته باشد.")
        }
        if (key.length == CLASSIC_LENGTH && CLASSIC_SHAPE.matches(key)) return ApiKeyValidation.Valid
        if (key.length in MODERN_MIN_LENGTH..MODERN_MAX_LENGTH && MODERN_SHAPE.matches(key)) {
            return ApiKeyValidation.Valid
        }
        if (key.length < CLASSIC_LENGTH || key.length > MODERN_MAX_LENGTH) {
            return ApiKeyValidation.Invalid(LENGTH_ERROR)
        }
        return ApiKeyValidation.Invalid(FORMAT_ERROR)
    }

    /** `AIza…Kx9` and `AQ.…Kx9` — safe to render in a header or log; never reversible. */
    fun mask(key: String?): String {
        val trimmed = key?.trim().orEmpty()
        if (trimmed.length <= 8) return if (trimmed.isEmpty()) "" else "••••"
        return trimmed.take(4) + "…" + trimmed.takeLast(4)
    }

    private const val LENGTH_ERROR =
        "طول کلید نادرست است؛ کلید جمنای یا ۳۹ نویسه است («AIza» به‌همراه ۳۵ نویسه) " +
            "یا کلید جدید «AQ» نقطه‌دار با ۴۰ تا ۵۳ نویسه."

    private const val FORMAT_ERROR =
        "قالب کلید شناخته نشده است؛ کلید معتبر جمنای یا با «AIza» و ۳۵ نویسه پس از آن آغاز می‌شود، " +
            "یا کلید جدید هوش مصنوعی است که با «AQ» آغاز شده و نقطه دارد (۴۰ تا ۵۳ نویسه)."
}

/**
 * SPEC.md §1 — the user's own Gemini key, stored encrypted at rest.
 *
 * `SharedPreferences` alone would leave the key readable to any root/backup inspection, so the
 * value is sealed with a device-bound AES-GCM key from the Android Keystore. Devices without a
 * usable keystore (a rooted kit, API 23 emulator without gms) fall back to private prefs rather
 * than failing the screen, and record that fact in [isPlaintextFallback].
 *
 * A device that never had a key still gets a working assistant: [readKey] degrades to the key
 * packaged from `.env` through `BuildConfig`. The packaged value is never copied into prefs, so
 * it stays out of the Keystore/plaintext bookkeeping and out of backups.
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
        // Saving a key of their own is how the user undoes an earlier «پاک کردن».
        editor.remove(KEY_CLEARED_FLAG)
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

    fun readKey(): String = userStoredKey() ?: packagedDefaultKey()

    fun hasKey(): Boolean = readKey().isNotEmpty()

    /** True when nothing was typed on this device, yet [readKey] still yields the packaged key. */
    fun hasUserStoredKey(): Boolean = userStoredKey() != null

    /** The settings copy differs: a typed key is the user's, the packaged one is the app's. */
    val isUsingPackagedDefault: Boolean
        get() = userStoredKey() == null && packagedDefaultKey().isNotEmpty()

    fun clear() {
        // «Clear» is an explicit opt-out, so it must not read back as «never had a key» and
        // silently revive the packaged default on the next launch.
        store.edit()
            .remove(KEY_ENCRYPTED)
            .remove(KEY_PLAINTEXT)
            .remove(KEY_FALLBACK_FLAG)
            .putBoolean(KEY_CLEARED_FLAG, true)
            .apply()
        isPlaintextFallback = false
    }

    private fun userStoredKey(): String? {
        val sealed = store.getString(KEY_ENCRYPTED, null)
        if (sealed != null) {
            runCatching { SealedApiKeyStore.decrypt(sealed) }.getOrNull()?.let { return it }
            // A keystore key that was wiped or rotated cannot recover the blob; do not loop on it.
            store.edit().remove(KEY_ENCRYPTED).apply()
        }
        return store.getString(KEY_PLAINTEXT, null)?.takeIf { it.isNotEmpty() }
    }

    private fun packagedDefaultKey(): String {
        if (store.getBoolean(KEY_CLEARED_FLAG, false)) return ""
        // BuildConfig is generated: on a build without a secret the field can be blank or still
        // hold the sample text, and either way the app should behave as if no key ships.
        val packaged = runCatching { BuildConfig.GEMINI_API_KEY }.getOrNull()?.trim().orEmpty()
        return if (packaged.uppercase() in PLACEHOLDER_VALUES) "" else packaged
    }

    @VisibleForTesting
    internal fun rawStoredValue(): String? = store.getString(KEY_ENCRYPTED, null)

    private companion object {
        const val PREFS_NAME = "rialkhan_api_key"
        const val KEY_ENCRYPTED = "gemini_key_sealed"
        const val KEY_PLAINTEXT = "gemini_key_plain"
        const val KEY_FALLBACK_FLAG = "gemini_key_fallback"
        const val KEY_CLEARED_FLAG = "gemini_key_cleared_by_user"

        val PLACEHOLDER_VALUES = setOf(
            "MY_GEMINI_API_KEY",
            "MY_API_KEY",
            "YOUR_GEMINI_API_KEY",
            "YOUR_API_KEY",
            "PASTE_YOUR_KEY_HERE",
            "API_KEY",
            "CHANGE_ME",
        )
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
