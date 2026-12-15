package com.rialkhan.app.domain.offline

/**
 * یک مدل دیداری Gemma در قالب `.litertlm` برای اجرای آفلاین.
 *
 * کاتالوگ باز است: همهٔ مدل‌ها به همهٔ کاربران نمایش داده می‌شوند و هیچ مدلی بر اساس رم دستگاه
 * پنهان یا قفل نمی‌شود. [isDirectlyDownloadable] فقط می‌گوید دانلود مستقیم از داخل برنامه ممکن
 * است یا نه؛ مدل‌های دروازه‌دار هاگینگ‌فیس (Gemma 3n) همچنان در فهرست می‌مانند ولی چون
 * چک‌سام SHA-256 آن‌ها تأیید نشده، برنامه هرگز دانلود مستقیم یا چک‌سام حدسی برایشان انجام نمی‌دهد.
 */
data class GemmaModelSpec(
    val id: String,
    val displayNameFa: String,
    val familyLabel: String,
    val fileName: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val sha256: String,
    val recommendedRamGb: Int,
    val supportsVision: Boolean = true,
    val requiresHuggingFaceAccess: Boolean = false,
) {
    val isDirectlyDownloadable: Boolean
        get() = !requiresHuggingFaceAccess && sha256.isNotBlank()
}

/**
 * فهرست ثابت و تأییدشدهٔ مدل‌های Gemma دیداری (بررسی‌شده در برابر API هاگینگ‌فیس).
 *
 * ترتیب [ALL] پایدار است: ابتدا مدل‌های آزاد Gemma 4 (E2B سپس E4B) و سپس مدل‌های دروازه‌دار
 * Gemma 3n (E2B سپس E4B). مدل‌های Gemma 3n برای دانلود دستی به حساب هاگینگ‌فیس نیاز دارند و
 * `sha256` آن‌ها عمداً خالی است تا وقتی رسماً تأیید نشده، هرگز مقدار حدسی ثبت نشود.
 */
object GemmaModelCatalog {

    const val ID_GEMMA4_E2B = "gemma-4-e2b"
    const val ID_GEMMA4_E4B = "gemma-4-e4b"
    const val ID_GEMMA3N_E2B = "gemma-3n-e2b"
    const val ID_GEMMA3N_E4B = "gemma-3n-e4b"

    private const val FAMILY_GEMMA4_FA = "خانوادهٔ Gemma ۴ (بینایی)"
    private const val FAMILY_GEMMA3N_FA = "خانوادهٔ Gemma 3n (بینایی)"

    val ALL: List<GemmaModelSpec> = listOf(
        GemmaModelSpec(
            id = ID_GEMMA4_E2B,
            displayNameFa = "Gemma 4 E2B",
            familyLabel = FAMILY_GEMMA4_FA,
            fileName = "gemma-4-E2B-it.litertlm",
            downloadUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
            sizeBytes = 2_481_831_936L,
            sha256 = "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415",
            recommendedRamGb = 4,
        ),
        GemmaModelSpec(
            id = ID_GEMMA4_E4B,
            displayNameFa = "Gemma 4 E4B",
            familyLabel = FAMILY_GEMMA4_FA,
            fileName = "gemma-4-E4B-it.litertlm",
            downloadUrl = "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/main/gemma-4-E4B-it.litertlm",
            sizeBytes = 3_486_040_064L,
            sha256 = "5fe10535721076d52470ace26f54952b1648fbbaf5e56f707e5432a74dc5bd1d",
            recommendedRamGb = 6,
        ),
        GemmaModelSpec(
            id = ID_GEMMA3N_E2B,
            displayNameFa = "Gemma 3n E2B",
            familyLabel = FAMILY_GEMMA3N_FA,
            fileName = "gemma-3n-E2B-it-int4.litertlm",
            downloadUrl = "https://huggingface.co/google/gemma-3n-E2B-it-litert-lm/resolve/main/gemma-3n-E2B-it-int4.litertlm",
            sizeBytes = 3_655_827_456L,
            sha256 = "",
            recommendedRamGb = 4,
            requiresHuggingFaceAccess = true,
        ),
        GemmaModelSpec(
            id = ID_GEMMA3N_E4B,
            displayNameFa = "Gemma 3n E4B",
            familyLabel = FAMILY_GEMMA3N_FA,
            fileName = "gemma-3n-E4B-it-int4.litertlm",
            downloadUrl = "https://huggingface.co/google/gemma-3n-E4B-it-litert-lm/resolve/main/gemma-3n-E4B-it-int4.litertlm",
            sizeBytes = 4_919_541_760L,
            sha256 = "",
            recommendedRamGb = 6,
            requiresHuggingFaceAccess = true,
        ),
    )

    fun byId(id: String): GemmaModelSpec? = ALL.firstOrNull { it.id == id }

    fun requireById(id: String): GemmaModelSpec =
        byId(id) ?: throw IllegalArgumentException("مدل آفلاین ناشناخته است: $id")
}
