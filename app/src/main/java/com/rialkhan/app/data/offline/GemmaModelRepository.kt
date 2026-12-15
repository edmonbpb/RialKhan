package com.rialkhan.app.data.offline

import android.content.Context
import com.rialkhan.app.data.network.AppNetworkManager
import com.rialkhan.app.domain.offline.GemmaModelCatalog
import com.rialkhan.app.domain.offline.GemmaModelSpec
import com.rialkhan.app.util.ThemePreferencesManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/** گام پیش‌فرض گزارش پیشرفت دانلود: ۵۱۲ کیلوبایت. */
const val PROGRESS_STEP_BYTES = 512L * 1024L

private const val COPY_BUFFER_BYTES = 64 * 1024
private const val HEX_DIGITS = "0123456789abcdef"
private const val UNKNOWN_MODEL_FA = "مدل آفلاین ناشناخته است."
private const val INCOMPLETE_DOWNLOAD_FA = "دانلود مدل ناقص ماند؛ می‌توانید دوباره ادامه دهید."
private const val TOO_LARGE_DOWNLOAD_FA =
    "حجم دریافتی از سرور بیشتر از اندازهٔ اعلام‌شدهٔ مدل است؛ فایل ناقص پاک شد."
private const val CHECKSUM_MISMATCH_FA =
    "چک‌سام SHA-256 فایل مدل با مقدار مورد انتظار نمی‌خواند؛ فایل دانلودشده پاک شد."
private const val MISSING_PART_FA = "فایل موقت مدل پیدا نشد؛ نمی‌توان آن را نهایی کرد."
private const val PROMOTE_FAILED_FA = "تغییر نام فایل موقت مدل به فایل نهایی ممکن نشد."

/** خطای دانلود مدل آفلاین با پیام روشن برای نمایش به کاربر. */
class ModelDownloadException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * انبار فایل‌های مدل روی دیسک: فایل نهایی `<id>.litertlm` و فایل موقت `<id>.litertlm.part`.
 *
 * از `java.nio.file.Files` استفاده نمی‌شود چون minSdk برابر ۲۴ است و آن API از ۲۶ در دسترس است.
 */
class GemmaModelStorage(private val modelsDir: File) {

    fun finalFile(id: String): File = File(modelsDir, "$id.litertlm")

    fun partFile(id: String): File = File(modelsDir, "$id.litertlm.part")

    fun partialBytes(id: String): Long {
        val part = partFile(id)
        return if (part.isFile) part.length() else 0L
    }

    fun hasInstalled(id: String): Boolean = finalFile(id).isFile

    fun installedIds(knownIds: Collection<String>): List<String> = knownIds.filter { hasInstalled(it) }

    fun delete(id: String) {
        finalFile(id).delete()
        discardPart(id)
    }

    fun discardPart(id: String) {
        val part = partFile(id)
        if (part.exists()) part.delete()
    }

    /** تغییر نام هم‌پوشه فایل موقت به فایل نهایی؛ اگر ناموفق باشد خطا می‌دهد و `.part` می‌ماند. */
    fun promote(id: String): File {
        val part = partFile(id)
        if (!part.isFile) throw IOException(MISSING_PART_FA)
        val target = finalFile(id)
        if (target.exists()) target.delete()
        modelsDir.mkdirs()
        if (!part.renameTo(target)) throw IOException(PROMOTE_FAILED_FA)
        return target
    }
}

/** پاسخ بازشده برای شروع یا ادامهٔ دانلود؛ بستن [close] وظیفهٔ مصرف‌کننده است. */
data class DownloadResponse(
    val append: Boolean,
    val totalBytes: Long?,
    val input: InputStream,
    val close: Closeable,
)

/** منبع شبکه‌ای دانلود؛ برای تست‌های JVM قابل جایگزینی است. */
fun interface DownloadSource {
    suspend fun open(url: String, rangeStart: Long): DownloadResponse
}

/** پیاده‌سازی OkHttp با درخواست بازه‌ای (`Range: bytes=<start>-`). */
class OkHttpDownloadSource(private val callFactory: Call.Factory) : DownloadSource {

    override suspend fun open(url: String, rangeStart: Long): DownloadResponse {
        val request = Request.Builder()
            .url(url)
            .header("Range", "bytes=$rangeStart-")
            .header("Accept-Encoding", "identity")
            .build()
        val response = callFactory.newCall(request).execute()
        val body = response.body
        if (response.code != 206 && response.code != 200) {
            response.close()
            throw IOException("HTTP ${response.code}: دانلود مدل رد شد")
        }
        if (body == null) {
            response.close()
            throw IOException("پاسخ سرور بدنه‌ای نداشت.")
        }
        val append = response.code == 206
        val totalBytes = if (append) {
            parseContentRangeTotal(response.header("Content-Range"))
        } else {
            body.contentLength().takeIf { it >= 0L }
        }
        return DownloadResponse(
            append = append,
            totalBytes = totalBytes,
            input = body.byteStream(),
            close = Closeable { response.close() },
        )
    }

    private fun parseContentRangeTotal(header: String?): Long? {
        val raw = header?.substringAfterLast('/', missingDelimiterValue = "")?.trim()
        if (raw.isNullOrEmpty() || raw == "*") return null
        return raw.toLongOrNull()
    }
}

/**
 * اگر دانلود مستقیم این مدل مجاز نیست، دلیل فارسی را برمی‌گرداند؛ در غیر این صورت `null`.
 *
 * مدل‌های دروازه‌دار Gemma 3n در فهرست می‌مانند ولی چون چک‌سام تأییدشده ندارند هرگز از داخل
 * برنامه دانلود نمی‌شوند.
 */
fun downloadRefusalReasonFa(spec: GemmaModelSpec?): String? = when {
    spec == null -> UNKNOWN_MODEL_FA
    spec.requiresHuggingFaceAccess ->
        "مدل «${spec.displayNameFa}» در هاگینگ‌فیس دسترسی دستی می‌خواهد و چک‌سام تأییدشده ندارد؛ " +
            "دانلود مستقیم از برنامه برای آن ممکن نیست."
    !spec.isDirectlyDownloadable -> "این مدل برای دانلود مستقیم در دسترس نیست."
    else -> null
}

/** همان بررسی بالا با شناسهٔ مدل؛ شناسهٔ ناشناخته هم دلیل رد دارد. */
fun downloadRefusalReasonFa(modelId: String): String? =
    downloadRefusalReasonFa(GemmaModelCatalog.byId(modelId))

/** هش SHA-256 جریانی یک فایل به صورت هگز کوچک‌حرف. */
fun sha256OfFile(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(COPY_BUFFER_BYTES)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            digest.update(buffer, 0, read)
        }
    }
    val bytes = digest.digest()
    val out = StringBuilder(bytes.size * 2)
    for (b in bytes) {
        val value = b.toInt() and 0xFF
        out.append(HEX_DIGITS[value ushr 4])
        out.append(HEX_DIGITS[value and 0x0F])
    }
    return out.toString()
}

/**
 * هستهٔ خالص دانلود: دانلود قابل‌ادامه در `.part`، بررسی اندازه و SHA-256 و سپس نهایی‌سازی.
 *
 * هیچ ارجاعی به Android ندارد تا در تست‌های JVM مستقیم آزموده شود.
 */
class ModelDownloadEngine(
    private val storage: GemmaModelStorage,
    private val source: DownloadSource,
    private val sha256Of: (File) -> String = ::sha256OfFile,
    private val progressStepBytes: Long = PROGRESS_STEP_BYTES,
) {

    suspend fun download(
        spec: GemmaModelSpec,
        onProgress: (bytes: Long, total: Long, percent: Int) -> Unit,
    ): File {
        val refusal = downloadRefusalReasonFa(spec)
        if (refusal != null) throw ModelDownloadException(refusal)

        val id = spec.id
        val size = spec.sizeBytes
        storage.finalFile(id).parentFile?.mkdirs()
        var offset = storage.partialBytes(id)
        if (offset > size) {
            storage.discardPart(id)
            offset = 0L
        }
        val part = storage.partFile(id)
        var lastReportedBytes = -1L

        fun report(bytes: Long) {
            val percent = if (size > 0L) {
                ((bytes * 100L) / size).toInt().coerceIn(0, 100)
            } else {
                100
            }
            lastReportedBytes = bytes
            onProgress(bytes, size, percent)
        }

        var written = offset
        if (offset < size) {
            val response = source.open(spec.downloadUrl, offset)
            try {
                val append = response.append && offset > 0L
                var received = if (append) offset else 0L
                var exceededSize = false
                FileOutputStream(part, append).use { output ->
                    val input: InputStream = response.input
                    val buffer = ByteArray(COPY_BUFFER_BYTES)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        if (received + read > size) {
                            exceededSize = true
                            break
                        }
                        output.write(buffer, 0, read)
                        received += read
                        if (lastReportedBytes < 0L || received - lastReportedBytes >= progressStepBytes) {
                            report(received)
                        }
                    }
                    output.flush()
                }
                if (exceededSize) {
                    storage.discardPart(id)
                    throw ModelDownloadException(TOO_LARGE_DOWNLOAD_FA)
                }
                written = received
            } finally {
                try {
                    response.close.close()
                } catch (_: Exception) {
                    // بستن منبع نباید خطای اصلی دانلود را بپوشاند.
                }
            }
        }

        if (written < size || !part.isFile) {
            throw ModelDownloadException(INCOMPLETE_DOWNLOAD_FA)
        }

        val actualSha = sha256Of(part).lowercase()
        val expectedSha = spec.sha256.lowercase()
        if (actualSha != expectedSha) {
            storage.discardPart(id)
            throw ModelDownloadException(CHECKSUM_MISMATCH_FA)
        }

        currentCoroutineContext().ensureActive()
        val finalFile = storage.promote(id)
        onProgress(size, size, 100)
        return finalFile
    }
}

/** قاعدهٔ انتخاب مدل فعال پس از دانلود یا حذف؛ خالص و بدون وابستگی به Android. */
object OfflineModelSelection {

    fun afterDownload(
        currentActiveId: String,
        installedIds: Collection<String>,
        downloadedId: String,
    ): String = if (currentActiveId.isBlank() || currentActiveId !in installedIds) {
        downloadedId
    } else {
        currentActiveId
    }

    fun afterDelete(currentActiveId: String, deletedId: String): String =
        if (currentActiveId == deletedId) "" else currentActiveId
}

/** نتیجهٔ درخواست دانلود یک مدل از داخل برنامه. */
sealed interface DownloadRequestOutcome {
    data object Enqueued : DownloadRequestOutcome
    data object AlreadyInstalled : DownloadRequestOutcome
    data class Refused(val reasonFa: String) : DownloadRequestOutcome
}

/**
 * نمای اندرویدی انبار و دانلود مدل‌های آفلاین؛ تنها کلاسی که به Context و WorkManager نیاز دارد.
 */
class GemmaModelRepository(
    context: Context,
    private val preferences: ThemePreferencesManager = ThemePreferencesManager(context),
    private val clientFactory: () -> OkHttpClient = {
        AppNetworkManager(preferences.current().networkConfig).getClient()
    },
) {

    private val appContext: Context = context.applicationContext
    private val storage = GemmaModelStorage(File(appContext.filesDir, "models"))

    fun installedModelIds(): List<String> =
        storage.installedIds(GemmaModelCatalog.ALL.map { it.id })

    fun activeModelId(): String = preferences.current().activeOfflineModelId

    fun installedActiveModel(): GemmaModelSpec? {
        val id = activeModelId()
        if (id.isBlank()) return null
        return GemmaModelCatalog.byId(id)?.takeIf { storage.hasInstalled(it.id) }
    }

    suspend fun performDownload(
        spec: GemmaModelSpec,
        onProgress: (bytes: Long, total: Long, percent: Int) -> Unit,
    ): File {
        val engine = ModelDownloadEngine(storage, OkHttpDownloadSource(clientFactory()))
        return withContext(Dispatchers.IO) {
            engine.download(spec, onProgress)
        }
    }

    fun requestDownload(modelId: String): DownloadRequestOutcome {
        val spec = GemmaModelCatalog.byId(modelId)
        val refusal = downloadRefusalReasonFa(spec)
        if (refusal != null) return DownloadRequestOutcome.Refused(refusal)
        if (storage.hasInstalled(modelId)) return DownloadRequestOutcome.AlreadyInstalled
        ModelDownloadWorker.enqueue(appContext, modelId)
        return DownloadRequestOutcome.Enqueued
    }

    fun cancelDownload(modelId: String) {
        ModelDownloadWorker.cancel(appContext, modelId)
        storage.discardPart(modelId)
    }

    fun deleteModel(modelId: String) {
        ModelDownloadWorker.cancel(appContext, modelId)
        storage.delete(modelId)
        val current = preferences.current().activeOfflineModelId
        val next = OfflineModelSelection.afterDelete(current, modelId)
        if (next != current) {
            preferences.update { it.copy(activeOfflineModelId = next) }
        }
    }

    fun setActiveModel(modelId: String): Boolean {
        if (!storage.hasInstalled(modelId)) return false
        preferences.update { it.copy(activeOfflineModelId = modelId) }
        return true
    }

    fun clearActiveModel() {
        preferences.update { it.copy(activeOfflineModelId = "") }
    }

    fun modelFile(spec: GemmaModelSpec): File = storage.finalFile(spec.id)
}
