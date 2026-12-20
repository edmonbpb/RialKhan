package com.rialkhan.app.data.offline

import android.content.Context
import android.os.StatFs
import com.rialkhan.app.data.network.AppNetworkManager
import com.rialkhan.app.domain.offline.DeviceCapabilityRules
import com.rialkhan.app.domain.offline.GemmaModelCatalog
import com.rialkhan.app.domain.offline.GemmaModelSpec
import com.rialkhan.app.domain.offline.modelSizeGiBFa
import com.rialkhan.app.util.ThemePreferencesManager
import kotlinx.coroutines.CancellationException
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

/** حداکثر فاصلهٔ زمانی گزارش پیشرفت دانلود: ۵۰۰ میلی‌ثانیه (برای نمایش لحظه‌ای سرعت روی شبکه‌های کند). */
const val PROGRESS_INTERVAL_MS = 500L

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
open class ModelDownloadException(
    message: String,
    cause: Throwable? = null,
    val retryable: Boolean = false,
) : IOException(message, cause)

/** فرادادهٔ فایل موقت (`<id>.litertlm.part.meta`) برای اعتبارسنجی ادامهٔ دانلود. */
data class PartMetadata(
    val etag: String? = null,
    val lastModified: String? = null,
    val totalBytes: Long? = null,
)

/**
 * اگر خطای دانلود موقت است `true` برمی‌گرداند تا کارگر بتواند با نگه‌داشتن `.part` دوباره تلاش کند.
 * خطاهای دائمی (چک‌سام، رد دسترسی، حجم بیش از حد) و لغو عمدی هرگز قابل‌تلاش دوباره نیستند.
 */
fun isRetryableDownloadFailure(error: Throwable): Boolean = when (error) {
    is CancellationException -> false
    is ModelDownloadException -> error.retryable
    is IOException -> true
    else -> false
}

private const val HTTP_416_PREFIX = "HTTP 416"

private fun isRangeNotSatisfiable(error: ModelDownloadException): Boolean =
    error.retryable && error.message.orEmpty().startsWith(HTTP_416_PREFIX)

/**
 * انبار فایل‌های مدل روی دیسک: فایل نهایی `<id>.litertlm` و فایل موقت `<id>.litertlm.part`.
 *
 * از `java.nio.file.Files` استفاده نمی‌شود چون minSdk برابر ۲۴ است و آن API از ۲۶ در دسترس است.
 */
class GemmaModelStorage(private val modelsDir: File) {

    fun finalFile(id: String): File = File(modelsDir, "$id.litertlm")

    fun partFile(id: String): File = File(modelsDir, "$id.litertlm.part")

    fun partMetaFile(id: String): File = File(modelsDir, "$id.litertlm.part.meta")

    /** خواندن فرادادهٔ `.part.meta`؛ فایل نبود یا خوانا نبود یعنی `null`. سطرها: etag، lastModified، totalBytes. */
    fun readPartMeta(id: String): PartMetadata? {
        val file = partMetaFile(id)
        if (!file.isFile) return null
        return try {
            val lines = file.readLines(Charsets.UTF_8)
            PartMetadata(
                etag = lines.getOrNull(0)?.takeIf { it.isNotEmpty() },
                lastModified = lines.getOrNull(1)?.takeIf { it.isNotEmpty() },
                totalBytes = lines.getOrNull(2)?.trim()?.toLongOrNull(),
            )
        } catch (_: IOException) {
            null
        }
    }

    fun savePartMeta(id: String, meta: PartMetadata) {
        modelsDir.mkdirs()
        val text = buildString {
            append(meta.etag.orEmpty()).append('\n')
            append(meta.lastModified.orEmpty()).append('\n')
            append(meta.totalBytes?.toString().orEmpty()).append('\n')
        }
        partMetaFile(id).writeText(text, Charsets.UTF_8)
    }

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
        val meta = partMetaFile(id)
        if (meta.exists()) meta.delete()
    }

    /** تغییر نام هم‌پوشه فایل موقت به فایل نهایی؛ اگر ناموفق باشد خطا می‌دهد و `.part` می‌ماند. */
    fun promote(id: String): File {
        val part = partFile(id)
        if (!part.isFile) throw IOException(MISSING_PART_FA)
        val target = finalFile(id)
        if (target.exists()) target.delete()
        modelsDir.mkdirs()
        if (!part.renameTo(target)) throw IOException(PROMOTE_FAILED_FA)
        val meta = partMetaFile(id)
        if (meta.exists()) meta.delete()
        return target
    }
}

/**
 * سرعت دانلود را به‌صورت لحظه‌ای از روی حجم تجمعی روی دیسک در آخرین پنجره اندازه می‌گیرد.
 *
 * بایت‌های پیشین (مثل `.part` ادامه‌یافته) در [initialBytes] خط پایه می‌شوند تا در سرعت اولیه
 * حساب نشوند. اگر حجم از نمونهٔ قبلی کمتر شود (شروع دوباره از صفر)، متر صفر و بازنشانی می‌شود.
 * خالص و بدون وابستگی به Android برای تست JVM.
 */
class DownloadSpeedMeter(
    initialBytes: Long = 0L,
    private val minWindowMs: Long = 500L,
    private val smoothingAlpha: Double = 1.0,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private var lastBytes: Long = initialBytes.coerceAtLeast(0L)
    private var lastSampleMs: Long = nowMs()
    private var smoothedSpeed: Double = 0.0

    fun update(totalBytesOnDisk: Long): Long {
        val bytes = totalBytesOnDisk.coerceAtLeast(0L)
        if (bytes < lastBytes) {
            lastBytes = bytes
            lastSampleMs = nowMs()
            smoothedSpeed = 0.0
            return 0L
        }
        val now = nowMs()
        val elapsedMs = now - lastSampleMs
        if (elapsedMs < minWindowMs) return smoothedSpeed.toLong()
        val deltaBytes = bytes - lastBytes
        lastBytes = bytes
        lastSampleMs = now
        if (deltaBytes <= 0L) {
            smoothedSpeed = 0.0
            return 0L
        }
        val instantSpeed = deltaBytes * 1000.0 / elapsedMs.toDouble()
        smoothedSpeed = if (smoothedSpeed <= 0.0) {
            instantSpeed
        } else {
            smoothingAlpha * instantSpeed + (1.0 - smoothingAlpha) * smoothedSpeed
        }
        return smoothedSpeed.toLong()
    }
}

/** پاسخ بازشده برای شروع یا ادامهٔ دانلود؛ بستن [close] وظیفهٔ مصرف‌کننده است. */
data class DownloadResponse(
    val append: Boolean,
    val totalBytes: Long?,
    val input: InputStream,
    val close: Closeable,
    val etag: String? = null,
    val lastModified: String? = null,
    val statusCode: Int = if (append) 206 else 200,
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
        val code = response.code
        if (code == 416) {
            response.close()
            throw ModelDownloadException(
                "$HTTP_416_PREFIX: بازهٔ درخواستی سرور قابل‌قبول نبود",
                retryable = true,
            )
        }
        if (code != 206 && code != 200) {
            response.close()
            val retryable = code == 429 || code in 500..599
            throw ModelDownloadException("HTTP $code: دانلود مدل رد شد", retryable = retryable)
        }
        if (body == null) {
            response.close()
            throw IOException("پاسخ سرور بدنه‌ای نداشت.")
        }
        val append = code == 206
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
            etag = response.header("ETag"),
            lastModified = response.header("Last-Modified"),
            statusCode = code,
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
    private val progressIntervalMs: Long = PROGRESS_INTERVAL_MS,
    private val nowMs: () -> Long = System::currentTimeMillis,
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
        var lastReportedMs = 0L

        fun report(bytes: Long) {
            val percent = if (size > 0L) {
                ((bytes * 100L) / size).toInt().coerceIn(0, 100)
            } else {
                100
            }
            lastReportedBytes = bytes
            lastReportedMs = nowMs()
            onProgress(bytes, size, percent)
        }

        var written = offset
        var cleanRestartUsed = false
        while (offset < size) {
            var existingMeta = storage.readPartMeta(id)
            val response = try {
                source.open(spec.downloadUrl, offset)
            } catch (error: ModelDownloadException) {
                if (offset > 0L && !cleanRestartUsed && isRangeNotSatisfiable(error)) {
                    // سرور بازهٔ درخواستی را نپذیرفت؛ `.part` کهنه دور ریخته و یک‌بار از صفر شروع می‌شود.
                    storage.discardPart(id)
                    offset = 0L
                    written = 0L
                    cleanRestartUsed = true
                    report(0L)
                    continue
                }
                throw error
            }
            val metaMismatch = response.append && offset > 0L &&
                !isMetadataCompatible(existingMeta, response, size)
            var exceededSize = false
            try {
                if (!metaMismatch) {
                    val append = response.append && offset > 0L
                    if (!append && offset > 0L) {
                        // سرور Range را نادیده گرفته و کل فایل را فرستاده؛ `.part` از صفر بازنویسی می‌شود.
                        storage.discardPart(id)
                        existingMeta = null
                        offset = 0L
                        written = 0L
                        report(0L)
                    }
                    val savedMeta = if (append) {
                        PartMetadata(
                            etag = response.etag ?: existingMeta?.etag,
                            lastModified = response.lastModified ?: existingMeta?.lastModified,
                            totalBytes = response.totalBytes ?: existingMeta?.totalBytes,
                        )
                    } else {
                        PartMetadata(
                            etag = response.etag,
                            lastModified = response.lastModified,
                            totalBytes = response.totalBytes,
                        )
                    }
                    storage.savePartMeta(id, savedMeta)
                    var received = if (append) offset else 0L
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
                            if (
                                lastReportedBytes < 0L ||
                                received - lastReportedBytes >= progressStepBytes ||
                                nowMs() - lastReportedMs >= progressIntervalMs
                            ) {
                                report(received)
                            }
                        }
                        output.flush()
                    }
                    if (!exceededSize) {
                        written = received
                    }
                }
            } finally {
                try {
                    response.close.close()
                } catch (_: Exception) {
                    // بستن منبع نباید خطای اصلی دانلود را بپوشاند.
                }
            }
            if (exceededSize) {
                storage.discardPart(id)
                throw ModelDownloadException(TOO_LARGE_DOWNLOAD_FA)
            }
            if (metaMismatch) {
                // نسخهٔ فایل روی سرور عوض شده؛ `.part` و فرادادهٔ کهنه پاک و یک‌بار از صفر دانلود می‌شود.
                storage.discardPart(id)
                if (cleanRestartUsed) throw ModelDownloadException(INCOMPLETE_DOWNLOAD_FA)
                offset = 0L
                written = 0L
                cleanRestartUsed = true
                report(0L)
                continue
            }
            break
        }

        if (written < size || !part.isFile) {
            throw ModelDownloadException(INCOMPLETE_DOWNLOAD_FA, retryable = true)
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

/**
 * سازگاری فرادادهٔ ذخیره‌شده با پاسخ ادامهٔ دانلود: اختلاف حجم کل، ETag یا Last-Modified
 * یعنی فایل روی سرور عوض شده و ادامهٔ کورکورانه فایل خراب می‌سازد.
 */
private fun isMetadataCompatible(
    existingMeta: PartMetadata?,
    response: DownloadResponse,
    expectedSizeBytes: Long,
): Boolean {
    if (response.totalBytes != null && response.totalBytes != expectedSizeBytes) return false
    val existingEtag = existingMeta?.etag?.takeIf { it.isNotBlank() }
    val responseEtag = response.etag?.takeIf { it.isNotBlank() }
    if (existingEtag != null && responseEtag != null && existingEtag != responseEtag) return false
    val existingLastModified = existingMeta?.lastModified?.takeIf { it.isNotBlank() }
    val responseLastModified = response.lastModified?.takeIf { it.isNotBlank() }
    if (existingLastModified != null && responseLastModified != null &&
        existingLastModified != responseLastModified
    ) return false
    return true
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
    private val freeStorageBytesProvider: () -> Long = {
        StatFs(context.applicationContext.filesDir.absolutePath).availableBytes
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
        val modelSpec = spec ?: return DownloadRequestOutcome.Refused(UNKNOWN_MODEL_FA)
        val rawPartial = partialBytes(modelId)
        val partial = if (rawPartial > modelSpec.sizeBytes) 0L else rawPartial
        val remaining = (modelSpec.sizeBytes - partial).coerceAtLeast(0L)
        val required = remaining + DeviceCapabilityRules.STORAGE_HEADROOM_BYTES
        if (freeStorageBytesProvider() < required) {
            val requiredFa = modelSizeGiBFa(required)
            return DownloadRequestOutcome.Refused(
                "فضای ذخیره‌سازی کافی نیست؛ برای دانلود این مدل به $requiredFa فضای آزاد نیاز است."
            )
        }
        ModelDownloadWorker.enqueue(appContext, modelId)
        return DownloadRequestOutcome.Enqueued
    }

    /** بایت‌های ذخیره‌شده در فایل موقت `.part`؛ صفر یعنی هنوز چیزی دانلود نشده است. */
    fun partialBytes(modelId: String): Long = storage.partialBytes(modelId)

    /** توقف موقت دانلود: کار پس‌زمینه لغو می‌شود ولی `.part` و `.part.meta` روی دیسک می‌مانند. */
    fun pauseDownload(modelId: String) {
        ModelDownloadWorker.cancel(appContext, modelId)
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
