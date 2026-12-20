package com.rialkhan.app.domain.offline

import com.rialkhan.app.domain.engine.PersianNumberUtil
import java.util.Locale
import kotlin.math.roundToInt

/** وضعیت نمایشی دانلود یک مدل آفلاین. */
enum class DownloadStatus { Running, Paused, Failed }

/**
 * وضعیت زندهٔ یک دانلود مدل آفلاین برای نمایش در کارت مدل. کاملاً خالص و JVM-محور است تا
 * تست‌ها بدون Android اجرا شوند.
 */
data class DownloadProgressSnapshot(
    val running: Boolean,
    val percent: Int,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val errorFa: String? = null,
    val status: DownloadStatus = when {
        running -> DownloadStatus.Running
        errorFa != null -> DownloadStatus.Failed
        else -> DownloadStatus.Paused
    },
    val speedBytesPerSecond: Long = 0L,
)

/**
 * نمای یک مدل در فهرست «مدل‌های آفلاین (Gemma)». کاتالوگ باز است: هیچ مدلی حذف نمی‌شود و
 * [advisory] فقط یک برچسب مشورتی نرم است.
 */
data class OfflineModelUi(
    val spec: GemmaModelSpec,
    val installed: Boolean,
    val active: Boolean,
    val advisory: DeviceAdvisory,
    val download: DownloadProgressSnapshot? = null,
    val isRecommended: Boolean = false,
)

/**
 * فهرست مدل‌های قابل نمایش را با همان ترتیب [specs] می‌سازد: فقط مدل‌های قابل دانلود مستقیم یا
 * مدل‌هایی که همین حالا نصب شده‌اند نمایش داده می‌شوند و مدل‌های دروازه‌ایِ نصب‌نشده پنهان می‌مانند.
 * [active] فقط وقتی درست است که مدل واقعاً نصب شده باشد و شناسه‌اش با [activeModelId] برابر باشد.
 * [isRecommended] فقط برای مدل پیشنهادی که هنوز نصب نشده درست است.
 */
fun buildOfflineModelsUi(
    specs: List<GemmaModelSpec>,
    activeModelId: String,
    installedIds: Collection<String>,
    advisories: Map<String, DeviceAdvisory>,
    downloads: Map<String, DownloadProgressSnapshot>,
    recommendedModelId: String? = null,
): List<OfflineModelUi> = specs
    .filter { it.isDirectlyDownloadable || it.id in installedIds }
    .map { spec ->
        val installed = spec.id in installedIds
        OfflineModelUi(
            spec = spec,
            installed = installed,
            active = installed && spec.id == activeModelId,
            advisory = advisories[spec.id] ?: DeviceAdvisory.Recommended,
            download = if (installed) null else downloads[spec.id],
            isRecommended = !installed && spec.id == recommendedModelId,
        )
    }

/**
 * وضعیت نهایی دانلود را از WorkManager و بایت‌های ذخیره‌شده روی دیسک می‌سازد تا پس از
 * ری‌استارت نیز پیشرفت نیمه‌کاره به صورت «متوقف موقت» نمایش داده شود.
 */
fun resolveDownloadSnapshot(
    workSnapshot: DownloadProgressSnapshot?,
    partialBytesOnDisk: Long,
    totalSizeBytes: Long,
): DownloadProgressSnapshot? {
    val partial = partialBytesOnDisk.coerceAtLeast(0L)
    if (workSnapshot == null) {
        if (partial <= 0L) return null
        val total = totalSizeBytes.coerceAtLeast(0L)
        val percent = if (total > 0L) ((partial * 100L) / total).toInt().coerceIn(0, 100) else 0
        return DownloadProgressSnapshot(
            running = false,
            percent = percent,
            bytesDownloaded = partial.coerceAtMost(if (total > 0L) total else partial),
            totalBytes = total,
            errorFa = null,
            status = DownloadStatus.Paused,
        )
    }
    val total = workSnapshot.totalBytes.takeIf { it > 0L } ?: totalSizeBytes.coerceAtLeast(0L)
    val isFailed = workSnapshot.status == DownloadStatus.Failed
    val bytes = if (isFailed) {
        partial.let { if (total > 0L) it.coerceAtMost(total) else it }
    } else {
        maxOf(workSnapshot.bytesDownloaded, partial)
            .let { if (total > 0L) it.coerceAtMost(total) else it }
    }
    val percent = if (total > 0L) {
        ((bytes * 100L) / total).toInt().coerceIn(0, 100)
    } else if (isFailed) {
        0
    } else {
        workSnapshot.percent
    }
    return workSnapshot.copy(
        bytesDownloaded = bytes,
        totalBytes = total,
        percent = percent,
        speedBytesPerSecond = if (workSnapshot.status == DownloadStatus.Running) {
            workSnapshot.speedBytesPerSecond
        } else {
            0L
        },
    )
}

/** رشتهٔ ذخیره‌شدهٔ موتور انتخابی را به enum برمی‌گرداند؛ مقدار ناشناخته یا خالی یعنی خودکار. */
fun scanEnginePreferenceOf(raw: String): ScanEnginePreference =
    runCatching { ScanEnginePreference.valueOf(raw) }.getOrNull() ?: ScanEnginePreference.Auto

/** حجم مدل را به گیگابایت با دو رقم اعشار و ارقام فارسی نمایش می‌دهد، مثل «۲٫۴۸ GB». */
fun modelSizeGiBFa(sizeBytes: Long): String {
    val formatted = String.format(Locale.US, "%.2f", sizeBytes / 1_000_000_000.0)
    return PersianNumberUtil.toPersianDisplay(formatted).replace('.', '\u066B') + " GB"
}

/** حجم را به گیگابایت با دو رقم اعشار و ارقام انگلیسی و جهت LTR نمایش می‌دهد، مثل «2.48 GB». */
fun modelSizeGbEn(sizeBytes: Long): String {
    val gigabytes = sizeBytes.coerceAtLeast(0L) / 1_000_000_000.0
    return String.format(Locale.US, "%.2f GB", gigabytes)
}

/** سرعت دانلود را به کیلوبایت یا مگابایت بر ثانیه با ارقام انگلیسی نمایش می‌دهد؛ صفر یا منفی یعنی null. */
fun downloadSpeedEn(bytesPerSecond: Long): String? {
    if (bytesPerSecond <= 0L) return null
    if (bytesPerSecond < 1_000_000L) {
        val kilobytes = (bytesPerSecond / 1_000.0).roundToInt().coerceAtLeast(1)
        return "$kilobytes KB/s"
    }
    return String.format(Locale.US, "%.1f MB/s", bytesPerSecond / 1_000_000.0)
}
