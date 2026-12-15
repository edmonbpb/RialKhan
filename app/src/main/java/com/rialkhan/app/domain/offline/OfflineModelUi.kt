package com.rialkhan.app.domain.offline

import com.rialkhan.app.domain.engine.PersianNumberUtil
import java.util.Locale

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
)

/**
 * فهرست کامل مدل‌ها را با همان ترتیب [specs] می‌سازد و هیچ مدلی را پنهان یا فیلتر نمی‌کند.
 * [active] فقط وقتی درست است که مدل واقعاً نصب شده باشد و شناسه‌اش با [activeModelId] برابر باشد.
 */
fun buildOfflineModelsUi(
    specs: List<GemmaModelSpec>,
    activeModelId: String,
    installedIds: Collection<String>,
    advisories: Map<String, DeviceAdvisory>,
    downloads: Map<String, DownloadProgressSnapshot>,
): List<OfflineModelUi> = specs.map { spec ->
    val installed = spec.id in installedIds
    OfflineModelUi(
        spec = spec,
        installed = installed,
        active = installed && spec.id == activeModelId,
        advisory = advisories[spec.id] ?: DeviceAdvisory.Recommended,
        download = if (installed) null else downloads[spec.id],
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
