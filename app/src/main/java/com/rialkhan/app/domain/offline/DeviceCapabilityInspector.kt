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
object DeviceCapabilityRules {

    /** سربارِ ۵۰۰ مگابایتیِ فضای دیسک که پیش از شروع دانلود باید آزاد بماند. */
    const val STORAGE_HEADROOM_BYTES: Long = 500L * 1024L * 1024L

    /** آستانهٔ هشدار نرم برای رم در دسترس (۱٫۵ گیگابایت). */
    private const val LOW_AVAILABLE_RAM_THRESHOLD_BYTES: Long = 1_500_000_000L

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
        totalRamBytes < spec.recommendedRamGb * 1_000_000_000L ->
            DeviceAdvisory.TightRamWarning
        else -> DeviceAdvisory.Recommended
    }

    /**
     * مشاورهٔ هوشمند: برای همهٔ [specs] برچسب مشورتی می‌سازد و تنها در صورت سازگاری کامل و
     * دانلود مستقیم، قوی‌ترین مدل را پیشنهاد می‌دهد. هیچ مدلی پنهان یا فیلتر نمی‌شود و نتیجه
     * صرفاً مشورتی است.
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
                summaryReasonFa = "«${best.displayNameFa}» برای این گوشی پیشنهاد می‌شود: رم کل ${modelSizeGiBFa(profile.totalRamBytes)}، فضای آزاد ${modelSizeGiBFa(profile.freeStorageBytes)}، پردازندهٔ ${profile.primaryAbi} با ${PersianNumberUtil.toPersianDisplay(profile.cpuCores.toString())} هسته.",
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
                warnings += "فضای ذخیره‌سازی کافی نیست؛ برای «${need.displayNameFa}» حدود ${modelSizeGiBFa(requiredBytes)} فضای آزاد لازم است ولی فقط ${modelSizeGiBFa(profile.freeStorageBytes)} آزاد است."
            }
            val ramShort = downloadable.filter {
                advisories[it.id] == DeviceAdvisory.TightRamWarning
            }
            if (ramShort.isNotEmpty()) {
                val need = ramShort.minByOrNull { it.recommendedRamGb }!!
                warnings += "حافظهٔ رم کافی نیست؛ «${need.displayNameFa}» حداقل ${PersianNumberUtil.toPersianDisplay(need.recommendedRamGb.toString())} گیگابایت رم نیاز دارد ولی رم کل دستگاه ${modelSizeGiBFa(profile.totalRamBytes)} است."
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
        get() = StatFs(context.filesDir.absolutePath).availableBytes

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
        val statFs = StatFs(context.filesDir.absolutePath)
        return DeviceHardwareProfile(
            totalRamBytes = memoryInfo.totalMem,
            availableRamBytes = memoryInfo.availMem,
            isLowMemory = memoryInfo.lowMemory,
            freeStorageBytes = statFs.availableBytes,
            totalStorageBytes = statFs.totalBytes,
            cpuCores = Runtime.getRuntime().availableProcessors(),
            supportedAbis = Build.SUPPORTED_ABIS.toList(),
            androidSdkInt = Build.VERSION.SDK_INT,
        )
    }
}
