package com.rialkhan.app.domain.offline

import android.app.ActivityManager
import android.content.Context
import android.os.StatFs

/**
 * برچسب مشورتیِ suitability یک مدل برای دستگاه. هیچ‌کدام از این حالت‌ها مدل را پنهان یا غیرفعال
 * نمی‌کند؛ فقط یک هشدار نرم برای کاربر است.
 */
enum class DeviceAdvisory {
    Recommended,
    TightRamWarning,
    InsufficientDiskSpace;

    val labelFa: String
        get() = when (this) {
            Recommended -> "مناسب برای این دستگاه"
            TightRamWarning -> "حافظهٔ رم کم است؛ ممکن است کند اجرا شود"
            InsufficientDiskSpace -> "فضای ذخیره‌سازی کافی نیست"
        }
}

/**
 * قواعد خالص و قابل آزمون روی JVM برای مشاورهٔ سازگاری مدل با دستگاه.
 *
 * اولویت تصمیم:
 * ۱. اگر فضای آزاد کمتر از حجم مدل به‌علاوهٔ [STORAGE_HEADROOM_BYTES] باشد، نتیجه
 *    [DeviceAdvisory.InsufficientDiskSpace] است (حتی اگر رم هم کم باشد).
 * ۲. در غیر این صورت اگر رم کل کمتر از `recommendedRamGb * 1e9` بایت باشد، نتیجه
 *    [DeviceAdvisory.TightRamWarning] است.
 * ۳. در غیر این صورت [DeviceAdvisory.Recommended] است.
 */
object DeviceCapabilityRules {

    /** سربارِ ۵۰۰ مگابایتیِ فضای دیسک که پیش از شروع دانلود باید آزاد بماند. */
    const val STORAGE_HEADROOM_BYTES: Long = 500L * 1024L * 1024L

    fun assessModelFit(
        spec: GemmaModelSpec,
        totalRamBytes: Long,
        freeStorageBytes: Long,
    ): DeviceAdvisory = when {
        freeStorageBytes < spec.sizeBytes + STORAGE_HEADROOM_BYTES ->
            DeviceAdvisory.InsufficientDiskSpace
        totalRamBytes < spec.recommendedRamGb * 1_000_000_000L ->
            DeviceAdvisory.TightRamWarning
        else -> DeviceAdvisory.Recommended
    }
}

/**
 * خوانندهٔ مشخصات سخت‌افزاری دستگاه از Android. منطق تصمیم در [DeviceCapabilityRules] است تا
 * تست‌های JVM هرگز به کلاس‌های Android وابسته نشوند.
 */
class DeviceCapabilityInspector(private val context: Context) {

    val totalRamBytes: Long
        get() {
            val activityManager =
                context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                    ?: return 0L
            val memoryInfo = ActivityManager.MemoryInfo()
            activityManager.getMemoryInfo(memoryInfo)
            return memoryInfo.totalMem
        }

    val freeStorageBytes: Long
        get() = StatFs(context.filesDir.absolutePath).availableBytes

    fun assess(spec: GemmaModelSpec): DeviceAdvisory =
        DeviceCapabilityRules.assessModelFit(
            spec = spec,
            totalRamBytes = totalRamBytes,
            freeStorageBytes = freeStorageBytes,
        )
}
