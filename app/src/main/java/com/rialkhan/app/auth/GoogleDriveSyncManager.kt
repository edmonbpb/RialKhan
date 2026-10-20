package com.rialkhan.app.auth

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.room.withTransaction
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.annotations.SerializedName
import com.rialkhan.app.BuildConfig
import com.rialkhan.app.data.local.AppDatabase
import com.rialkhan.app.data.local.entity.ChatMessageEntity
import com.rialkhan.app.data.local.entity.HistoryItemEntity
import com.rialkhan.app.data.local.entity.ReceiptMediaEntity
import com.rialkhan.app.data.media.ReceiptMediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The document format written by both the local and the cloud backup.
 *
 * Schema 2 adds the receipt-picture manifest. The pictures themselves are NOT in here: 600 of them
 * base64-ed into one JSON would make an ~80 MB document that every press re-uploads whole, so each
 * travels as its own appDataFolder file and this document only names them. A schema-1 copy still
 * restores — Gson leaves [media] empty — which is the point of a default rather than a required field.
 */
data class BackupPayload(
    @SerializedName("schemaVersion") val schemaVersion: Int = CURRENT_SCHEMA,
    @SerializedName("exportedAtEpochMs") val exportedAtEpochMs: Long = System.currentTimeMillis(),
    @SerializedName("appVersion") val appVersion: String = BuildConfig.VERSION_NAME,
    @SerializedName("history") val history: List<HistoryItemEntity> = emptyList(),
    @SerializedName("chat") val chat: List<ChatMessageEntity> = emptyList(),
    @SerializedName("media") val media: List<ReceiptMediaEntity> = emptyList(),
) {
    companion object {
        /** 1 = amounts and chat only; 2 = plus the receipt-picture manifest. */
        const val CURRENT_SCHEMA = 2
    }
}

/**
 * B-53 — the one fact the automatic backup lane asks between two ticks: *did any row change*.
 *
 * It is built from the rows and never from the document, because the document cannot answer that
 * question. [BackupPayload.exportedAtEpochMs] defaults to `System.currentTimeMillis()` and neither
 * payload reader in this module ever passes one in, so two serialisations of identical data already
 * differ — and [BackupEnvelopeCodec.seal] puts a fresh random AES-GCM IV in front of the bytes on
 * top of that. A hash over either would report "changed" on every single tick, which is exactly how
 * «فقط وقتی داده عوض شده بفرستد» would become a lie and a per-minute re-upload of the user's own
 * quota.
 *
 * Each table the backup carries contributes three ASCII numbers, in a fixed order:
 *  1. how many rows it holds;
 *  2. the newest value of that table's own change-dating column — [HistoryItemEntity.timestamp],
 *     [ChatMessageEntity.timestamp], [ReceiptMediaEntity.createdAt], the real column names;
 *  3. a digest of every row's content, mixed commutatively so the order the DAO returns rows in
 *     cannot change the answer (the three tables are read with three different `ORDER BY` clauses).
 *
 * The digest is the part that keeps an in-place edit from hiding. Count plus max timestamp alone
 * would miss a note edited on an existing row, and a row *is* editable here — `HistoryDao.update`
 * exists. Because each row's hash carries its own id, moving an amount from one row to another
 * changes two hashes and therefore the sum.
 *
 * Two columns are deliberately not inputs to any row hash: [ReceiptMediaEntity.remoteId] and
 * [ReceiptMediaEntity.uploadedAt]. Both are written *by a push* (`recordRemoteId` after each
 * picture lands), so a fingerprint that noticed them would report "changed" the instant after every
 * successful backup and push again on the next tick, forever.
 *
 * Nothing here is a clock, a random value or a Drive id, so the same three lists always give the
 * same string — on this device, and on a second handset holding the same rows.
 */
internal fun backupFingerprintOf(
    history: List<HistoryItemEntity>,
    chat: List<ChatMessageEntity>,
    media: List<ReceiptMediaEntity>,
): String = listOf(
    fingerprintSection("h", history.size, history.maxOfOrNull { it.timestamp } ?: 0L) {
        history.sumOf { historyRowHash(it) }
    },
    fingerprintSection("c", chat.size, chat.maxOfOrNull { it.timestamp } ?: 0L) {
        chat.sumOf { chatRowHash(it) }
    },
    fingerprintSection("m", media.size, media.maxOfOrNull { it.createdAt } ?: 0L) {
        media.sumOf { mediaRowHash(it) }
    },
).joinToString(separator = ";")

/** `tag:count:newestStamp:digest` — one table's three numbers, ASCII digits only. */
private fun fingerprintSection(
    tag: String,
    count: Int,
    newestStamp: Long,
    digestOf: () -> Long,
): String = "$tag:$count:$newestStamp:${digestOf()}"

private fun historyRowHash(row: HistoryItemEntity): Long = mixFields(
    row.id, row.rawAmount, row.rialAmount, row.tomanAmount, row.tomanWords,
    row.timestamp, row.type, row.receiptType, row.notes,
)

private fun chatRowHash(row: ChatMessageEntity): Long = mixFields(
    row.id, row.role, row.messageText, row.timestamp, row.isVoice, row.referencedAmount,
)

/**
 * Every column of a receipt row except the two the Drive lane writes for its own bookkeeping — see
 * the note on [backupFingerprintOf]: a push must never be able to make the next tick look changed.
 */
private fun mediaRowHash(row: ReceiptMediaEntity): Long = mixFields(
    row.historyId, row.fileName, row.bytes, row.width, row.height, row.createdAt,
)

/**
 * FNV-1a over the fields a backup would carry for one row.
 *
 * Not `data class hashCode()`: that one folds in [ReceiptMediaEntity.remoteId] and
 * [ReceiptMediaEntity.uploadedAt], and a hash function nobody pinned would let a Kotlin change
 * silently re-shuffle every stored fingerprint. The width is a `Long` because the per-table digest
 * is a sum of these and 32 bits collide on a few thousand rows.
 */
private fun mixFields(vararg fields: Any?): Long {
    var hash = FNV64_OFFSET_BASIS
    for (field in fields) {
        val text = field?.toString() ?: EMPTY_FIELD
        for (char in text) {
            hash = (hash xor char.code.toLong()) * FNV64_PRIME
        }
        // A separator between fields, so `ab` + `c` cannot read as `a` + `bc`.
        hash = (hash xor FIELD_SEPARATOR) * FNV64_PRIME
    }
    return hash
}

private const val FNV64_OFFSET_BASIS = -3750763034362895579L
private const val FNV64_PRIME = 1099511628211L
private const val FIELD_SEPARATOR = 31L
private const val EMPTY_FIELD = "\u0000"

/**
 * PRD.md §4.6 — every result a backup or restore can produce.
 *
 * The cloud and the local routes are deliberately separate types: a file written to internal
 * storage is not "backed up", and only [CloudPushed] may read as a cloud success because it is the
 * only case the Drive HTTP response can build. [Skipped] is what a missing token produces, which
 * is neither success nor crash.
 *
 * Case names are the ones the settings screen's exhaustive `when` already binds, so they are kept
 * rather than renamed.
 */
sealed class SyncOutcome {
    data class Restored(val historyCount: Int, val chatCount: Int) : SyncOutcome()
    data class LocalFileWritten(val path: String) : SyncOutcome()
    /**
     * [tokenRejected] marks the refusals that are Google's *authorization* answer rather than a
     * transport fault: Drive said 401/403 to the bearer token. The settings screen can only offer a
     * way out for those, so the difference has to survive as a field instead of living in the wording.
     */
    data class Failed(val reasonFa: String, val tokenRejected: Boolean = false) : SyncOutcome()
    data class Skipped(val reasonFa: String) : SyncOutcome()

    /**
     * The v2 push: the manifest document plus the pictures it names. [imagesFailed] is not folded
     * into a success word, because a backup that silently lacks yesterday's receipts is exactly the
     * kind of half-truth this register is full of corrections about.
     *
     * B-53 — [documentFingerprint] is what [backupFingerprintOf] computed for the rows that actually
     * went up. The automatic lane needs the baseline of *the data it sent*, not of whatever the
     * tables happened to hold when it read them: a row inserted while the pictures were still
     * travelling has to look changed on the next tick, or it never gets backed up at all.
     */
    data class CloudPushed(
        val fileName: String,
        val bytes: Long,
        val historyCount: Int,
        val imagesSent: Int,
        val imagesFailed: Int,
        val documentFingerprint: String? = null,
    ) : SyncOutcome()

    /**
     * A restore that ran, with the copy it made of the data it replaced.
     *
     * B-53 — [documentFingerprint] names the account's rows as they now sit on this device. Without
     * it the first tick after a restore would read "changed" — the tables really did just change —
     * and push the copy it received straight back into the same account, for no reason but a missing
     * baseline.
     */
    data class CloudRestored(
        val historyCount: Int,
        val chatCount: Int,
        val imagesRestored: Int,
        val imagesMissing: Int,
        val snapshotPath: String,
        val documentFingerprint: String? = null,
    ) : SyncOutcome()
}

/**
 * The Drive app-data wire format, free of Android types so a plain JVM unit test can assert it.
 *
 * Three rules from Google's own reference drive the shapes here, and breaking any one of them is
 * what made the earlier implementation a lie rather than a backup:
 *  1. a hidden-app-data upload is `multipart/related` whose FIRST part is the JSON metadata and
 *     whose metadata declares `"parents": ["appDataFolder"]` — `multipart/form-data` is rejected;
 *  2. a listing that does not send `spaces=appDataFolder` searches the ordinary Drive root, so a
 *     match found there is not this app's backup;
 *  3. a second upload of the same snapshot is a `PATCH` on the id already held, not a fresh
 *     `POST` that leaves a duplicate behind on every press of the button.
 */
object DriveBackupProtocol {

    const val UPLOAD_BASE = "https://www.googleapis.com/upload/drive/v3/files"
    const val FILES_BASE = "https://www.googleapis.com/drive/v3/files"
    const val APP_DATA_FOLDER = "appDataFolder"

    /**
     * The OAuth scope every call here needs. Owned by the protocol, not by the identity layer, so
     * whatever hands out a token asks for exactly the scope this object's URLs are valid for.
     */
    const val APP_DATA_SCOPE = "https://www.googleapis.com/auth/drive.appdata"

    /** The sealed envelope this app owns; the legacy name is reused so old copies are replaced. */
    const val BACKUP_FILE_NAME = "rialkhan_backup.rkb"
    const val LEGACY_BACKUP_FILE_NAME = "rialkhan_backup.json"

    const val METADATA_MEDIA_TYPE = "application/json; charset=UTF-8"
    const val CONTENT_MEDIA_TYPE = "application/octet-stream"

    private const val RELATED = "multipart/related"
    private const val UPLOAD_FIELDS = "id,name,modifiedTime"

    /**
     * `nextPageToken` is asked for in the same `fields` as the files, because a listing that does not
     * name the token cannot be paged: the caller reads one page, sees no token and concludes the
     * folder holds a thousand files, when it may hold ten thousand. Everything below about pages
     * depends on this string.
     */
    private const val LIST_FIELDS = "files(id,name,modifiedTime,size),nextPageToken"

    /** How many files Drive may put in one page of [LIST_FIELDS] — the API's own maximum. */
    const val LIST_PAGE_SIZE = 1000

    /** The shapes Drive has been measured to print for `modifiedTime`, most precise first. */
    private val RFC_3339_PATTERNS = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
    )

    /**
     * Metadata for one hidden-app-data file. `parents` is what keeps it out of the normal Drive.
     *
     * It is also what Drive refuses on an update: measured on the SM-A155F, the second push of the
     * same picture answered 403 with `fieldNotWritable — The parents field is not directly writable
     * in update requests`. A file already in the app folder stays there, so the field is only sent
     * when the file is being created.
     */
    fun metadataJson(
        name: String = BACKUP_FILE_NAME,
        gson: Gson = Gson(),
        createsNewFile: Boolean = true,
    ): String {
        val fields = linkedMapOf<String, Any>("name" to name, "mimeType" to CONTENT_MEDIA_TYPE)
        if (createsNewFile) fields["parents"] = listOf(APP_DATA_FOLDER)
        return gson.toJson(fields)
    }

    /**
     * The only listing this app may trust: `spaces=appDataFolder` is mandatory, otherwise the
     * response describes the user's My Drive and a "backup found" there is a fiction.
     */
    fun listFilesUrl(
        name: String = BACKUP_FILE_NAME,
        legacyName: String = LEGACY_BACKUP_FILE_NAME,
    ): String {
        val query = "(name = '$name' or name = '$legacyName') and trashed = false"
        return FILES_BASE +
            "?spaces=" + APP_DATA_FOLDER +
            "&q=" + percentEncode(query) +
            "&orderBy=" + percentEncode("modifiedTime desc") +
            "&fields=" + percentEncode(LIST_FIELDS)
    }

    /**
     * One listing for the whole space, so a hundred receipt files cost one round trip rather than a
     * hundred. Still `spaces=appDataFolder`: a name match in the user's ordinary Drive is not a file
     * this app owns and must never be overwritten by it.
     *
     * [pageToken] is the token the previous page's body handed back, or null for the first page.
     * It is appended last on purpose: `listAllUrl(token)` is then byte-for-byte `listAllUrl(null)`
     * plus `&pageToken=…`, so a change to the query cannot make one page differ from another.
     *
     * A blank token is treated as no token rather than sent as `pageToken=`, which is a request for
     * a page Drive cannot name.
     */
    fun listAllUrl(pageToken: String? = null): String = FILES_BASE +
        "?spaces=" + APP_DATA_FOLDER +
        "&q=" + percentEncode("trashed = false") +
        "&pageSize=" + LIST_PAGE_SIZE +
        "&fields=" + percentEncode(LIST_FIELDS) +
        (pageToken?.takeIf { it.isNotBlank() }?.let { "&pageToken=" + percentEncode(it) } ?: "")

    fun createUploadUrl(): String = UPLOAD_BASE + "?uploadType=multipart&fields=" + percentEncode(UPLOAD_FIELDS)

    fun updateUploadUrl(fileId: String): String =
        UPLOAD_BASE + "/" + percentEncode(fileId) + "?uploadType=multipart&fields=" + percentEncode(UPLOAD_FIELDS)

    fun downloadUrl(fileId: String): String = FILES_BASE + "/" + percentEncode(fileId) + "?alt=media"

    /** Which HTTP call the upsert becomes: create only when the appData space holds no backup. */
    data class UploadPlan(val url: String, val method: String, val createsNewFile: Boolean)

    fun uploadPlan(existingFileId: String?): UploadPlan = if (existingFileId.isNullOrBlank()) {
        UploadPlan(url = createUploadUrl(), method = "POST", createsNewFile = true)
    } else {
        UploadPlan(url = updateUploadUrl(existingFileId), method = "PATCH", createsNewFile = false)
    }

    /**
     * `multipart/related` with the metadata part first. OkHttp adds each part's `Content-Type`
     * from the body, and — unlike `MultipartBody.Builder().setType(MultipartBody.FORM)` — emits no
     * `form-data` disposition, which is the only shape Drive's `uploadType=multipart` accepts.
     */
    fun relatedMultipartBody(metadataJson: String, payload: ByteArray): MultipartBody =
        MultipartBody.Builder()
            .setType(RELATED.toMediaType())
            .addPart(metadataJson.toRequestBody(METADATA_MEDIA_TYPE.toMediaType()))
            .addPart(payload.toRequestBody(CONTENT_MEDIA_TYPE.toMediaType()))
            .build()

    /** Newest exact-name match wins, then a legacy-named file, so an old copy is patched not doubled. */
    fun findBackupFileId(
        listResponseBody: String?,
        name: String = BACKUP_FILE_NAME,
        legacyName: String = LEGACY_BACKUP_FILE_NAME,
    ): String? = indexFiles(listResponseBody)[name] ?: indexFiles(listResponseBody)[legacyName]

    /**
     * Every file this app owns in the hidden space, by name. One listing covers a hundred receipt
     * images: asking per file would cost a round trip each, and the push that exists to save the user
     * their money-path time would take minutes of nothing but headers.
     */
    fun indexFiles(listResponseBody: String?): Map<String, String> {
        val root = runCatching { JsonParser.parseString(listResponseBody.orEmpty()).asJsonObject }.getOrNull()
        val files = root?.get("files") as? JsonArray ?: return emptyMap()
        return files.mapNotNull { it as? JsonObject }
            .mapNotNull { json ->
                val id = json.optString("id")
                val name = json.optString("name")
                if (id.isNullOrBlank() || name.isNullOrBlank()) null else name to id
            }
            .toMap()
    }

    /**
     * The token for the page after this one, or null when the listing is finished.
     *
     * Null and blank are the same answer here: Drive omits the field on the last page, and a body
     * that is not a listing at all (an error body, an empty string, a truncated response) must not be
     * read as "there is more". A caller that loops on this must therefore stop, which is why the
     * blank case returns null rather than an empty token that would be sent back to Drive forever.
     */
    fun nextPageToken(listResponseBody: String?): String? {
        val root = runCatching { JsonParser.parseString(listResponseBody.orEmpty()).asJsonObject }.getOrNull()
        return root?.optString("nextPageToken")?.takeIf { it.isNotBlank() }
    }

    /**
     * The id Drive names for a file it just stored, or null. A 2xx that did not say which file it
     * wrote is not a confirmed upload, and an id is what every later `PATCH` needs.
     */
    fun storedFileId(responseBody: String?): String? = runCatching {
        JsonParser.parseString(responseBody.orEmpty()).asJsonObject.optString("id")
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /**
     * The newest `modifiedTime` Drive reports for [name], as epoch milliseconds, or null.
     *
     * [indexFiles] has asked the API for this field on every listing since the v2 protocol landed
     * (see [LIST_FIELDS]) and then thrown the value away. B-53 picks it up, because it is the only
     * fact on the wire that says *someone else wrote to this account* — and an automatic push that
     * cannot see that would quietly replace the backup a second handset made minutes ago, which is
     * the one thing a manual press could claim the user meant.
     *
     * Returned as null for a file that is not in the listing, a body that is not JSON, and a stamp
     * this parser does not recognise: "no evidence" and "the cloud is newer" are different answers and
     * only one of them may stop a backup. Drive stamps UTC and prints it as RFC 3339 with a `Z`, with
     * the millisecond part present in practice and optional on the wire, so both shapes are tried.
     */
    fun modifiedTimeMillis(listResponseBody: String?, name: String): Long? {
        val root = runCatching { JsonParser.parseString(listResponseBody.orEmpty()).asJsonObject }.getOrNull()
        val files = root?.get("files") as? JsonArray ?: return null
        return files.mapNotNull { it as? JsonObject }
            .filter { it.optString("name") == name }
            .mapNotNull { rawModifiedTime -> parseRfc3339ToEpochMs(rawModifiedTime) }
            .maxOrNull()
    }

    /** One `SimpleDateFormat`, not `java.time`: `minSdk` is 24 and core-library desugaring is off. */
    private fun parseRfc3339ToEpochMs(json: JsonObject): Long? {
        val text = json.optString("modifiedTime")?.takeIf { it.isNotBlank() } ?: return null
        for (pattern in RFC_3339_PATTERNS) {
            val parsed = runCatching {
                val format = java.text.SimpleDateFormat(pattern, java.util.Locale.US)
                format.timeZone = java.util.TimeZone.getTimeZone("GMT")
                format.parse(text)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    /**
     * No token is a state of the world, not an error the user caused, and never a success: this is
     * what a [DriveTokenSource] with no session or no granted scope must be allowed to produce.
     */
    fun noTokenOutcome(): SyncOutcome = SyncOutcome.Skipped(NO_DRIVE_TOKEN_FA)

    fun percentEncode(value: String): String {
        val out = StringBuilder()
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            val code = byte.toInt() and 0xFF
            val safe = code in 'a'.code..'z'.code || code in 'A'.code..'Z'.code || code in '0'.code..'9'.code ||
                code == '-'.code || code == '.'.code || code == '_'.code || code == '~'.code
            if (safe) {
                out.append(code.toChar())
            } else {
                out.append('%').append(code.toString(16).uppercase().padStart(2, '0'))
            }
        }
        return out.toString()
    }

    /**
     * Why Drive said no, in Google's own words when it gave any.
     *
     * The sentence used to name a cause — a missing `drive.appdata` scope — that was only ever a
     * guess: on the test phone Drive answered 403 twice while the app held a token it believed was
     * scoped, and the message pointed the user at a permission screen that was not the problem.
     * [googleErrorReason] is what Google actually wrote in the body, so the advice can be wrong at
     * worst in the same way Google is wrong, and no worse.
     */
    fun uploadRefusedFa(code: Int, googleReason: String? = null): String {
        val reason = googleReason?.takeIf { it.isNotBlank() }?.let { "دلیلِ خودِ گوگل: «$it»." }
            // With nothing from Google the scope is the likeliest cause, and saying so as a
            // possibility is the most this function is allowed to claim.
            ?: "توکن باید دامنهٔ drive.appdata داشته باشد."
        return when (code) {
            401, 403 -> "توکن دسترسی Drive این درخواست را نپذیرفت (کد $code). $reason " +
                "هیچ فایلی در ابر ساخته یا عوض نشد."

            else -> "آپلود در Drive با کد $code رد شد و هیچ فایلی ساخته نشد. $reason " +
                "در صورت تحریم منطقه‌ای، سامانهٔ دی‌ان‌اس را در تنظیمات شبکه فعال کنید."
        }
    }

    /** The `error.message` of a Drive JSON error body, or null when the body was not one. */
    fun googleErrorReason(body: String?): String? {
        if (body.isNullOrBlank()) return null
        val parsed = runCatching {
            Gson().fromJson(body, JsonObject::class.java)?.getAsJsonObject("error")
        }.getOrNull() ?: return null
        val message = parsed.get("message")?.takeIf { it.isJsonPrimitive }?.asString
        val status = parsed.get("status")?.takeIf { it.isJsonPrimitive }?.asString
        val reason = parsed.getAsJsonArray("errors")
            ?.takeIf { it.size() > 0 }
            ?.get(0)?.asJsonObject
            ?.get("reason")?.takeIf { it.isJsonPrimitive }?.asString
        return listOfNotNull(status?.let { "وضعیت $it" }, reason?.let { "دلیل $it" }, message)
            .joinToString(" — ")
            .takeIf { it.isNotBlank() }
    }

    fun listRefusedFa(code: Int): String = "دریافت فهرست فایل‌ها با کد $code رد شد."

    fun contentRefusedFa(code: Int): String = "دریافت محتوا با کد $code رد شد."

    /**
     * Why a whole-space listing stopped before it reached the end of the folder.
     *
     * A separate sentence from [listRefusedFa] because the two are not the same fault: a refusal is
     * Drive saying no, while an unfinished listing is this app deciding it has read enough. Only one
     * of them has an HTTP code, and only one of them is the app's own limit.
     */
    fun listingIncompleteFa(): String = "دریافت فهرست فایل‌ها کامل نبود؛ پس هیچ چیزی عوض نشد."

    private const val NO_DRIVE_TOKEN_FA =
        "توکن دسترسی Drive برای این حساب صادر نشد؛ از پشتیبان‌گیری محلی استفاده کنید."
}

/**
 * The envelope every backup — local file or Drive copy — travels in.
 *
 * AES-GCM with the IV in front and the header as authenticated data, mirroring
 * [com.rialkhan.app.util.SealedApiKeyStore] but kept independent of it and of `android.*` so the
 * round trip is testable off-device. The bytes themselves are what both routes store, so no
 * plaintext JSON is ever written to disk, not even as a temporary upload snapshot.
 */
object BackupEnvelopeCodec {

    /** "RKB" plus the envelope format number. */
    val MAGIC: ByteArray = byteArrayOf('R'.code.toByte(), 'K'.code.toByte(), 'B'.code.toByte(), 1)

    const val IV_LENGTH = 12
    const val TAG_LENGTH_BITS = 128
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    fun isSealed(bytes: ByteArray): Boolean =
        bytes.size > MAGIC.size + IV_LENGTH && MAGIC.indices.all { bytes[it] == MAGIC[it] }

    /** Files written before sealing existed were bare JSON; they still restore, just unencrypted. */
    fun looksLikeLegacyJson(bytes: ByteArray): Boolean = bytes.firstOrNull() == '{'.code.toByte()

    fun seal(key: SecretKey, plainJson: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(MAGIC)
        return MAGIC + cipher.iv + cipher.doFinal(plainJson)
    }

    fun open(key: SecretKey, envelope: ByteArray): ByteArray {
        if (!isSealed(envelope)) throw IOException("ساختار فایل پشتیبان قابل خواندن نیست.")
        val iv = envelope.copyOfRange(MAGIC.size, MAGIC.size + IV_LENGTH)
        val body = envelope.copyOfRange(MAGIC.size + IV_LENGTH, envelope.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_LENGTH_BITS, iv))
        cipher.updateAAD(MAGIC)
        return cipher.doFinal(body)
    }
}

/** Raised when a sealed backup exists but this device's Keystore key cannot open it. */
class BackupSealMismatchException(cause: Throwable?) : IOException(
    "the backup is sealed with another device's key",
    cause,
)

/** Raised when this device has no usable Keystore key at all, so nothing may be sealed or opened. */
class BackupKeyUnavailableException(cause: Throwable?) : IOException(
    "this device has no backup key in the Keystore",
    cause,
)

/**
 * The device-bound AES key for the sealed copies this app can only ever open on this handset.
 *
 * Deliberately a different Keystore alias from the Gemini key: rotating or clearing one must not
 * silently destroy the other.
 *
 * What this key seals is the local backup file (`rialkhan_latest.rkb`, written by `sealedEnvelope`
 * and read back by `payloadFromBytes`) and the `pre_restore_<millis>.rkb` snapshot
 * [CloudBackupEngine] takes before a restore rewrites the rows. Keystore material is
 * non-exportable, so both open only here: a copy handed to a second handset would need the payload
 * re-sealed with that handset's own key, nothing in this app re-seals, and those reads honestly
 * report [BackupSealMismatchException].
 *
 * What this key does *not* seal is the Drive copy. [CloudBackupEngine] seals the backup document
 * (`rialkhan_backup.rkb`) and every receipt picture beside it with the account's own AES key, kept
 * as `rialkhan_key.rkk` in the same hidden app folder ([CloudDataKey]) — Keystore material cannot
 * travel, so carrying is exactly what that second key is for. A handset signed into the same
 * account therefore reads the cloud backup with no password and no re-sealing; what stays locked
 * to one handset is a local file. [BackupSealMismatchException] is raised by both routes, so on
 * the cloud route it means the account's key no longer matches its own document rather than
 * "wrong handset".
 *
 * Unproven: no restore from Drive has ever been run on a second physical phone. Everything above
 * is read from this code, not measured on two handsets.
 */
object BackupDeviceKey {

    private const val ANDROID_KEY_STORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "rialkhan_backup_key"

    fun obtain(): SecretKey {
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

/**
 * PRD.md §4.6 / TASKS.md §5.5 tab 4 — the local half of backup and restore.
 *
 * The cloud route lives in [CloudBackupEngine], which is where the receipt pictures and the
 * account's own data key are handled. This class keeps the file the user can hand to any storage app:
 * its result is [SyncOutcome.LocalFileWritten] and it never borrows cloud wording, because a file
 * sitting on this handset is not "backed up" however the button reads.
 *
 * It seals the same [BackupPayload] document the cloud ships, but with this device's Keystore key —
 * the non-exportable half of the design, and the reason a local file will not open on a second phone.
 */
class GoogleDriveSyncManager(
    context: Context,
    private val database: AppDatabase,
    private val mediaStore: ReceiptMediaStore,
    private val gson: Gson = Gson(),
) {

    private val appContext = context.applicationContext
    private val backupDir = File(appContext.filesDir, "backups").apply { mkdirs() }
    private val latestLocalFile = File(backupDir, LATEST_FILE_NAME)
    private val legacyLocalFile = File(backupDir, LEGACY_FILE_NAME)

    /** Serialises the database and writes the sealed envelope to internal storage. */
    suspend fun exportToLocalFile(): SyncOutcome = withContext(Dispatchers.IO) {
        val envelope = try {
            sealedEnvelope()
        } catch (error: Exception) {
            return@withContext SyncOutcome.Failed(sealFailureFa(error))
        }
        try {
            latestLocalFile.writeBytes(envelope)
            SyncOutcome.LocalFileWritten(latestLocalFile.absolutePath)
        } catch (error: Exception) {
            SyncOutcome.Failed(" نوشتن فایل پشتیبان محلی ممکن نشد: ${error.localizedMessage}")
        }
    }

    /** A `file://` Uri suitable for the system share sheet. */
    fun latestLocalBackupUri(): Uri? = when {
        latestLocalFile.isFile -> Uri.fromFile(latestLocalFile)
        legacyLocalFile.isFile -> Uri.fromFile(legacyLocalFile)
        else -> null
    }

    suspend fun restoreFromLocalFile(): SyncOutcome = withContext(Dispatchers.IO) {
        val file = listOf(latestLocalFile, legacyLocalFile).firstOrNull { it.isFile }
            ?: return@withContext SyncOutcome.Skipped("هیچ فایل پشتیبان محلی وجود ندارد.")
        importBytes(runCatching { file.readBytes() }.getOrNull() ?: ByteArray(0))
    }


    private suspend fun importBytes(bytes: ByteArray): SyncOutcome = withContext(Dispatchers.IO) {
        val payload = try {
            payloadFromBytes(bytes)
        } catch (error: BackupSealMismatchException) {
            return@withContext SyncOutcome.Failed(KEY_MISMATCH_FA)
        } catch (error: BackupKeyUnavailableException) {
            return@withContext SyncOutcome.Failed(NO_KEYSTORE_FA)
        } catch (error: Exception) {
            return@withContext SyncOutcome.Failed(
                "فایل پشتیبان خوانده نشد: ${error.localizedMessage}",
            )
        }
        importPayload(payload)
    }

    /**
     * The live rows, sealed with this device's key. Throws when either step refused to work.
     *
     * Only the local file uses this. The cloud copy is sealed by [CloudBackupEngine] with the
     * account's own key, precisely because a Keystore key cannot be carried to a second handset.
     */
    private suspend fun sealedEnvelope(): ByteArray = withContext(Dispatchers.IO) {
        val json = gson.toJson(readPayload()).toByteArray(Charsets.UTF_8)
        val key = runCatching { BackupDeviceKey.obtain() }
            .getOrElse { throw BackupKeyUnavailableException(it) }
        runCatching { BackupEnvelopeCodec.seal(key, json) }
            .getOrElse { throw BackupKeyUnavailableException(it) }
    }

    /** A missing Keystore key and a failing database are different truths; say the one that holds. */
    private fun sealFailureFa(error: Exception): String = when (error) {
        is BackupKeyUnavailableException -> NO_KEYSTORE_FA
        else -> "پشتیبان ساخته نشد: ${error.localizedMessage}"
    }

    private fun payloadFromBytes(bytes: ByteArray): BackupPayload = when {
        BackupEnvelopeCodec.isSealed(bytes) -> {
            val key = runCatching { BackupDeviceKey.obtain() }
                .getOrElse { throw BackupKeyUnavailableException(it) }
            val plain = try {
                BackupEnvelopeCodec.open(key, bytes)
            } catch (error: Exception) {
                throw BackupSealMismatchException(error)
            }
            readJson(String(plain, Charsets.UTF_8))
        }

        BackupEnvelopeCodec.looksLikeLegacyJson(bytes) -> readJson(String(bytes, Charsets.UTF_8))
        else -> throw IOException("فایل پشتیبان خالی است.")
    }

    private suspend fun readPayload(): BackupPayload = withContext(Dispatchers.IO) {
        BackupPayload(
            history = database.historyDao().getAllHistory().first(),
            chat = database.chatDao().getAllMessages().first(),
            media = database.receiptMediaDao().getAll().first(),
        )
    }

    private fun readJson(text: String): BackupPayload {
        if (text.isBlank()) throw IOException("فایل پشتیبان خالی است.")
        return gson.fromJson(text, BackupPayload::class.java)
            ?: throw IOException("ساختار فایل پشتیبان قابل خواندن نیست.")
    }

    /**
     * A restore replaces the tables inside one transaction: a half-applied backup would leave the
     * user with a history that silently disagrees with their receipts.
     *
     * The receipt pictures are reconciled right after, because a picture is filed under the id of the
     * row it came from: if 7 belonged to a grocery bill and the restored 7 is a card transfer, the
     * old photo must not follow it.
     */
    private suspend fun importPayload(payload: BackupPayload): SyncOutcome = withContext(Dispatchers.IO) {
        if (payload.schemaVersion > BackupPayload.CURRENT_SCHEMA) {
            return@withContext SyncOutcome.Skipped(
                "این فایل برای نسخهٔ جدیدتری از برنامه ساخته شده است (اسکیم ${payload.schemaVersion})."
            )
        }
        // The commit of this transaction is the point of no return: until it closes the tables still
        // hold what this device had, and once it closes the rows are the incoming ones, so a throw
        // from either side of that line is a different promise to the user.
        try {
            database.withTransaction {
                database.historyDao().clearAll()
                database.chatDao().clearAll()
                database.historyDao().insertAll(payload.history)
                database.chatDao().insertAll(payload.chat)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            return@withContext SyncOutcome.Failed("$RESTORE_FAILED_DATA_KEPT_FA: ${error.localizedMessage}")
        }

        return@withContext try {
            mediaStore.reconcileWith(payload.history.map { it.id }.toSet())
            SyncOutcome.Restored(payload.history.size, payload.chat.size)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            SyncOutcome.Failed("$RESTORE_FAILED_DATA_REPLACED_FA: ${error.localizedMessage}")
        }
    }

    companion object {
        private const val LATEST_FILE_NAME = "rialkhan_latest.rkb"
        private const val LEGACY_FILE_NAME = "rialkhan_latest.json"

        private const val RESTORE_FAILED_DATA_KEPT_FA =
            "\u0628\u0627\u0632\u06cc\u0627\u0628\u06cc\u0020\u0646\u0627\u0645\u0648\u0641\u0642\u0020\u0628\u0648\u062f\u0020\u0648\u0020\u062f\u0627\u062f\u0647\u200c\u0647\u0627\u06cc\u0020\u0641\u0639\u0644\u06cc\u0020\u062d\u0641\u0638\u0020\u0634\u062f\u0646\u062f"

        private const val RESTORE_FAILED_DATA_REPLACED_FA =
            "\u0628\u0627\u0632\u06cc\u0627\u0628\u06cc\u0020\u06a9\u0627\u0645\u0644\u0020\u0646\u0634\u062f\u0020\u0648\u0020\u062f\u0627\u062f\u0647\u200c\u0647\u0627\u06cc\u0020\u0641\u0639\u0644\u06cc\u0020\u062c\u0627\u06cc\u06af\u0632\u06cc\u0646\u0020\u0634\u062f\u0647\u200c\u0627\u0646\u062f"

        /** Writing plaintext rows would contradict the settings screen's claim of an encrypted file. */
        private const val NO_KEYSTORE_FA =
            "کلید رمزنگاری این دستگاه در Keystore در دسترس نیست؛ برای جلوگیری از ساخته‌شدن فایل " +
                "رمزنگاری‌نشده، پشتیبان ساخته نشد."

        private const val KEY_MISMATCH_FA =
            "این فایل پشتیبان با کلید دستگاه دیگری رمزنگاری شده است و روی این دستگاه باز نمی‌شود؛ " +
                "کلید از Keystore همین گوشی می‌آید و از آن بیرون نمی‌رود."
    }
}

private fun JsonObject.optString(key: String): String? =
    if (has(key) && !get(key).isJsonNull) get(key).asString else null
