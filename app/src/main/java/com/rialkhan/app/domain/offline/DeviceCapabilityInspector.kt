package com.rialkhan.app.domain.offline

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
import com.rialkhan.app.domain.engine.PersianNumberUtil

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
/** مقدار گیگابایتی را با ارقام انگلیسی داخل جداساز LTR (LRI/PDI) برمی‌گرداند تا در متن فارسی جابه‌جا نشود. */
private fun ltrGb(bytes: Long): String = "\u2066${modelSizeGbEn(bytes)}\u2069"

/**
 * تعداد هسته‌های پردازنده را از محتوای `/sys/devices/system/cpu/possible` می‌خواند؛
 * نمونه‌ها: `"0-7"` → ۸، `"0-3,6-7"` → ۶، `"0"` → ۱. ورودی نامعتبر یا خالی null می‌دهد.
 */
internal fun parseCpuCoreCount(possibleRange: String?): Int? {
    val raw = possibleRange?.trim().orEmpty()
    if (raw.isEmpty()) return null
    var total = 0
    for (part in raw.split(',')) {
        val token = part.trim()
        if (token.isEmpty()) return null
        val bounds = token.split('-')
        val start: Int
        val end: Int
        when (bounds.size) {
            1 -> {
                start = bounds[0].toIntOrNull() ?: return null
                end = start
            }
            2 -> {
                start = bounds[0].toIntOrNull() ?: return null
                end = bounds[1].toIntOrNull() ?: return null
            }
            else -> return null
        }
        if (start < 0 || end < start) return null
        total += end - start + 1
    }
    return total.takeIf { it > 0 }
}

object DeviceCapabilityRules {

    /** سربارِ ۵۰۰ مگابایتیِ فضای دیسک که پیش از شروع دانلود باید آزاد بماند. */
    const val STORAGE_HEADROOM_BYTES: Long = 500L * 1024L * 1024L

    /**
     * درصد رمِ اسمی که پس از کسر سهم کرنل/GPU/مودم در `totalMem` گزارش‌شده توسط Android باقی
     * می‌ماند؛ گوشی ۴ گیگابایتی حدود ۳٫۶ تا ۳٫۹ گیگابایت گزارش می‌دهد.
     */
    const val RAM_USABLE_RATIO_PERCENT: Int = 90

    /** آستانهٔ هشدار نرم برای رم در دسترس (۱٫۵ گیگابایت). */
    private const val LOW_AVAILABLE_RAM_THRESHOLD_BYTES: Long = 1_500_000_000L

    private fun hasEnoughRam(spec: GemmaModelSpec, totalRamBytes: Long): Boolean =
        totalRamBytes >= spec.recommendedRamGb * 1_000_000_000L * RAM_USABLE_RATIO_PERCENT / 100

    fun assessModelFit(
        spec: GemmaModelSpec,
        totalRamBytes: Long,
        freeStorageBytes: Long,
    ): DeviceAdvisory = when {
        freeStorageBytes < spec.sizeBytes + STORAGE_HEADROOM_BYTES ->
            DeviceAdvisory.InsufficientDiskSpace
        !hasEnoughRam(spec, totalRamBytes) ->
            DeviceAdvisory.TightRamWarning
        else -> DeviceAdvisory.Recommended
    }

    /** بررسی فضا با کسر بایت‌های ازقبل‌دانلودشده تا ادامهٔ دانلود نیمه‌کاره مسدود نشود. */
    fun hasEnoughStorageToResume(
        spec: GemmaModelSpec,
        partialBytes: Long,
        freeStorageBytes: Long,
    ): Boolean {
        // A .part larger than the model is corrupt; the engine discards it and restarts from zero.
        val effectivePartial = if (partialBytes > spec.sizeBytes) 0L else partialBytes.coerceAtLeast(0L)
        val remaining = (spec.sizeBytes - effectivePartial).coerceAtLeast(0L)
        return remaining + STORAGE_HEADROOM_BYTES <= freeStorageBytes
    }

    fun assessModelFitWithPartial(
        spec: GemmaModelSpec,
        totalRamBytes: Long,
        freeStorageBytes: Long,
        partialBytes: Long,
    ): DeviceAdvisory = when {
        !hasEnoughStorageToResume(spec, partialBytes, freeStorageBytes) ->
            DeviceAdvisory.InsufficientDiskSpace
        !hasEnoughRam(spec, totalRamBytes) ->
            DeviceAdvisory.TightRamWarning
        else -> DeviceAdvisory.Recommended
    }

    /**
     * مشاورهٔ هوشمند: برای همهٔ [specs] برچسب مشورتی می‌سازد و تنها در صورت سازگاری کامل و
     * دانلود مستقیم، قوی‌ترین مدل را پیشنهاد می‌دهد. فیلتر کردن مدل‌هایی که مستقیماً قابل دانلود
     * نیستند (مدل‌های دروازه‌ایِ نصب‌نشده) در `buildOfflineModelsUi` انجام می‌شود و نتیجهٔ این
     * تابع صرفاً مشورتی است.
     */
    fun recommendBestModel(
        specs: List<GemmaModelSpec>,
        profile: DeviceHardwareProfile,
        partialBytesByModelId: Map<String, Long> = emptyMap(),
    ): ModelRecommendation {
        val advisories = specs.associate { spec ->
            spec.id to assessModelFitWithPartial(
                spec = spec,
                totalRamBytes = profile.totalRamBytes,
                freeStorageBytes = profile.freeStorageBytes,
                partialBytes = partialBytesByModelId[spec.id] ?: 0L,
            )
        }
        val warnings = mutableListOf<String>()
        val lowAvailableRam = profile.isLowMemory ||
            profile.availableRamBytes in 1 until LOW_AVAILABLE_RAM_THRESHOLD_BYTES
        if (lowAvailableRam) {
            warnings += "حافظهٔ رم در دسترس در حال حاضر کم است؛ ممکن است مدل کند اجرا شود یا متوقف شود."
        }
        if (!profile.supportsArm64) {
            warnings += "پردازندهٔ این دستگاه از arm64-v8a پشتیبانی نمی‌کند؛ اجرای مدل‌های Gemma روی این دستگاه پشتیبانی نمی‌شود."
            return ModelRecommendation(
                recommendedModelId = null,
                perModelAdvisory = advisories,
                summaryReasonFa = "پردازندهٔ این گوشی از arm64-v8a پشتیبانی نمی‌کند، بنابراین هیچ مدل Gemma برای آن پیشنهاد نمی‌شود. همهٔ مدل‌ها همچنان در فهرست قابل مشاهده‌اند.",
                warningsFa = warnings,
            )
        }
        val candidates = specs.filter { spec ->
            spec.isDirectlyDownloadable && advisories[spec.id] == DeviceAdvisory.Recommended
        }
        if (candidates.isNotEmpty()) {
            val best = candidates.maxWithOrNull(
                compareBy<GemmaModelSpec> { it.recommendedRamGb }.thenBy { it.sizeBytes },
            )!!
            return ModelRecommendation(
                recommendedModelId = best.id,
                perModelAdvisory = advisories,
                summaryReasonFa = "«${best.displayNameFa}» برای این گوشی پیشنهاد می‌شود: رم کل ${ltrGb(profile.totalRamBytes)}، فضای آزاد ${ltrGb(profile.freeStorageBytes)}، پردازندهٔ ${profile.primaryAbi} با ${PersianNumberUtil.toPersianDisplay(profile.cpuCores.toString())} هسته.",
                warningsFa = warnings,
            )
        }
        val downloadable = specs.filter { it.isDirectlyDownloadable }
        if (downloadable.isEmpty()) {
            warnings += "در این فهرست مدلی برای دانلود مستقیم وجود ندارد؛ مدل‌های دروازه‌دار باید دستی از هاگینگ‌فیس دریافت شوند."
        } else {
            val diskShort = downloadable.filter {
                advisories[it.id] == DeviceAdvisory.InsufficientDiskSpace
            }
            if (diskShort.isNotEmpty()) {
                val need = diskShort.minByOrNull { it.sizeBytes + STORAGE_HEADROOM_BYTES }!!
                val requiredBytes = need.sizeBytes + STORAGE_HEADROOM_BYTES
                warnings += "فضای ذخیره‌سازی کافی نیست؛ برای «${need.displayNameFa}» حدود ${ltrGb(requiredBytes)} فضای آزاد لازم است ولی فقط ${ltrGb(profile.freeStorageBytes)} آزاد است."
            }
            val ramShort = downloadable.filter {
                advisories[it.id] == DeviceAdvisory.TightRamWarning
            }
            if (ramShort.isNotEmpty()) {
                val need = ramShort.minByOrNull { it.recommendedRamGb }!!
                warnings += "حافظهٔ رم کافی نیست؛ «${need.displayNameFa}» حداقل ${PersianNumberUtil.toPersianDisplay(need.recommendedRamGb.toString())} گیگابایت رم نیاز دارد ولی رم کل دستگاه ${ltrGb(profile.totalRamBytes)} است."
            }
        }
        return ModelRecommendation(
            recommendedModelId = null,
            perModelAdvisory = advisories,
            summaryReasonFa = "هیچ مدل Gemma با مشخصات فعلی این گوشی سازگار نیست؛ همهٔ مدل‌ها همچنان در فهرست قابل مشاهده‌اند اما پیش از اجرا باید رم یا فضای ذخیره‌سازی بررسی شود.",
            warningsFa = warnings,
        )
    }
}

/** خلاصهٔ سخت‌افزار و فضای دستگاه برای مشاورهٔ انتخاب مدل. */
data class DeviceHardwareProfile(
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val isLowMemory: Boolean,
    val freeStorageBytes: Long,
    val totalStorageBytes: Long,
    val cpuCores: Int,
    val supportedAbis: List<String>,
    val androidSdkInt: Int,
) {
    val supportsArm64: Boolean
        get() = "arm64-v8a" in supportedAbis

    val primaryAbi: String
        get() = supportedAbis.firstOrNull().orEmpty()
}

/** نتیجهٔ مشاورهٔ هوشمند: مدل پیشنهادی (یا null)، برچسب هر مدل، دلیل و هشدارهای نرم. */
data class ModelRecommendation(
    val recommendedModelId: String?,
    val perModelAdvisory: Map<String, DeviceAdvisory>,
    val summaryReasonFa: String,
    val warningsFa: List<String>,
)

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
        get() = runCatching { StatFs(context.filesDir.absolutePath).availableBytes }
            .getOrDefault(0L)

    fun assess(spec: GemmaModelSpec): DeviceAdvisory =
        DeviceCapabilityRules.assessModelFit(
            spec = spec,
            totalRamBytes = totalRamBytes,
            freeStorageBytes = freeStorageBytes,
        )

    /** یک‌بار خواندن کامل مشخصات سخت‌افزاری و فضای دستگاه از Android. */
    fun inspect(): DeviceHardwareProfile {
        val activityManager =
            context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memoryInfo)
        val storage = runCatching {
            StatFs(context.filesDir.absolutePath).let { it.availableBytes to it.totalBytes }
        }.getOrDefault(0L to 0L)
        val sysCpuCores = runCatching {
            parseCpuCoreCount(java.io.File("/sys/devices/system/cpu/possible").readText())
        }.getOrNull()
        return DeviceHardwareProfile(
            totalRamBytes = memoryInfo.totalMem,
            availableRamBytes = memoryInfo.availMem,
            isLowMemory = memoryInfo.lowMemory,
            freeStorageBytes = storage.first,
            totalStorageBytes = storage.second,
            cpuCores = sysCpuCores ?: Runtime.getRuntime().availableProcessors(),
            supportedAbis = Build.SUPPORTED_ABIS.toList(),
            androidSdkInt = Build.VERSION.SDK_INT,
        )
    }
}
