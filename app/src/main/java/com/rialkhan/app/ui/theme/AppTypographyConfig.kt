package com.rialkhan.app.ui.theme

import androidx.annotation.FontRes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.rialkhan.app.R

/**
 * TASKS.md §4.2 — the dynamic typography engine.
 *
 * Screens in this app set type sizes with [fs] rather than a literal `sp`, and inherit the
 * family from [LocalTextStyle], so a single change in Settings re-faces and re-scales every
 * label, button and heading at once (TEST_PLAN.md §4.2).
 */
enum class AppFontFamily(
    val titleFa: String,
    val subtitleFa: String,
    @param:FontRes val regularRes: Int,
    @param:FontRes val mediumRes: Int,
    @param:FontRes val semiBoldRes: Int,
    @param:FontRes val boldRes: Int,
) {
    VAZIRMATN(
        titleFa = "وزیرمتن",
        subtitleFa = "قلم رسمی و محبوب فارسی با تناسب کامل حروف و ارقام",
        regularRes = R.font.vazirmatn_regular,
        mediumRes = R.font.vazirmatn_medium,
        semiBoldRes = R.font.vazirmatn_medium,
        boldRes = R.font.vazirmatn_bold,
    ),
    MARKAZI_TEXT(
        titleFa = "مرکزی متن",
        subtitleFa = "قلم کتابی و مطبوعاتی با کشیدگی سنتی",
        regularRes = R.font.markazi_text_regular,
        mediumRes = R.font.markazi_text_medium,
        semiBoldRes = R.font.markazi_text_semi_bold,
        boldRes = R.font.markazi_text_bold,
    ),
    RUBIK(
        titleFa = "روبیک",
        subtitleFa = "قلم هندسی مدرن با گوشه‌های نرم",
        regularRes = R.font.rubik_regular,
        mediumRes = R.font.rubik_medium,
        semiBoldRes = R.font.rubik_medium,
        boldRes = R.font.rubik_bold,
    ),
    SYSTEM(
        titleFa = "قلم سیستم",
        subtitleFa = "فونت پیش‌فرض اندروید برای حداکثر سازگاری",
        regularRes = 0,
        mediumRes = 0,
        semiBoldRes = 0,
        boldRes = 0,
    ),
    MONOSPACE(
        titleFa = "ماشین‌تحریر",
        subtitleFa = "طرح مونوسپیس برای تراز ستون ارقام مالی",
        regularRes = 0,
        mediumRes = 0,
        semiBoldRes = 0,
        boldRes = 0,
    );

    /** Zero resource ids mean "fall back to the platform family". */
    fun toFontFamily(): FontFamily = if (regularRes == 0) {
        when (this) {
            MONOSPACE -> FontFamily.Monospace
            else -> FontFamily.Default
        }
    } else {
        FontFamily(
            Font(regularRes, FontWeight.Normal),
            Font(mediumRes, FontWeight.Medium),
            Font(semiBoldRes, FontWeight.SemiBold),
            Font(boldRes, FontWeight.Bold),
        )
    }
}

/** PRD.md §4.5 — four fixed steps, matching the 88/100/115/130 percent labels. */
enum class AppFontSize(val titleFa: String, val labelFa: String, val scale: Float) {
    COMPACT("فشرده", "۸۸٪", 0.88f),
    STANDARD("استاندارد", "۱۰۰٪", 1.00f),
    LARGE("بزرگ", "۱۱۵٪", 1.15f),
    EXTRA_LARGE("خیلی بزرگ", "۱۳۰٪", 1.30f);

    companion object {
        /** Clamped to the SPEC.md §5.2 window of 0.85 – 1.30. */
        fun fromScale(scale: Float): AppFontSize = entries.minByOrNull {
            kotlin.math.abs(it.scale - scale.coerceIn(0.85f, 1.30f))
        } ?: STANDARD
    }
}

/** The five text palettes offered in Settings; `null` means "keep the skin's own colours". */
enum class AppFontColorPreference(
    val titleFa: String,
    val onSurfaceOverride: Color?,
    val onVariantOverride: Color?,
) {
    THEME_DEFAULT("پیش‌فرض پوسته", null, null),
    MAX_CONTRAST("کنتراست حداکثری", Color(0xFFFFFFFF), Color(0xFFE2E8F0)),
    SOFT_SMOKY("دودی ملایم", Color(0xFFE5E7EB), Color(0xFFA8B3C2)),
    EMERALD_GREEN("سبز زمردی", Color(0xFF6EE7B7), Color(0xFFA7F3D0)),
    AMBER_GOLD("طلایی کهربایی", Color(0xFFFDE68A), Color(0xFFFCD34D));

    fun apply(palette: ThemeColors): ThemeColors {
        val dark = palette.isDark
        return when (this) {
            THEME_DEFAULT -> palette
            MAX_CONTRAST -> palette.copy(
                onSurface = if (dark) Color(0xFFFFFFFF) else Color(0xFF000000),
                onBackground = if (dark) Color(0xFFFFFFFF) else Color(0xFF000000),
                onSurfaceVariant = if (dark) Color(0xFFE2E8F0) else Color(0xFF111827),
            )
            SOFT_SMOKY -> palette.copy(
                onSurface = if (dark) Color(0xFFE5E7EB) else Color(0xFF1F2937),
                onBackground = if (dark) Color(0xFFE5E7EB) else Color(0xFF1F2937),
                onSurfaceVariant = if (dark) Color(0xFFA8B3C2) else Color(0xFF4B5563),
            )
            EMERALD_GREEN -> palette.copy(
                onSurface = if (dark) Color(0xFFA7F3D0) else Color(0xFF065F46),
                onBackground = if (dark) Color(0xFFA7F3D0) else Color(0xFF065F46),
                onSurfaceVariant = if (dark) Color(0xFF6EE7B7) else Color(0xFF047857),
            )
            AMBER_GOLD -> palette.copy(
                onSurface = if (dark) Color(0xFFFDE68A) else Color(0xFF92400E),
                onBackground = if (dark) Color(0xFFFDE68A) else Color(0xFF92400E),
                onSurfaceVariant = if (dark) Color(0xFFFCD34D) else Color(0xFFB45309),
            )
        }
    }
}

data class AppTypographyConfig(
    val family: AppFontFamily = AppFontFamily.VAZIRMATN,
    val size: AppFontSize = AppFontSize.STANDARD,
    val colorPreference: AppFontColorPreference = AppFontColorPreference.THEME_DEFAULT,
) {
    val scale: Float get() = size.scale
    val fontFamily: FontFamily get() = family.toFontFamily()
}

val LocalFontScale = staticCompositionLocalOf { 1.0f }
val LocalAppTypography = staticCompositionLocalOf { AppTypographyConfig() }

/** Scale-aware replacement for a literal `n.sp` inside a composable. */
@Composable
fun fs(base: Int): TextUnit = (base * LocalFontScale.current).sp

/**
 * Builds the Material 3 type scale at [scale] percent.
 * Base values follow the M3 spec; every step is multiplied, never rounded to a preset,
 * so intermediate slider positions stay continuous (SPEC.md §5.2).
 */
fun createCustomTypography(config: AppTypographyConfig): Typography {
    val family = config.fontFamily
    val s = config.scale

    fun style(sizeSp: Int, lineSp: Int, weight: FontWeight, spacingEm: Float = 0f) = TextStyle(
        fontFamily = family,
        fontWeight = weight,
        fontSize = (sizeSp * s).sp,
        lineHeight = (lineSp * s).sp,
        letterSpacing = spacingEm.sp,
    )

    return Typography(
        displayLarge = style(57, 64, FontWeight.Black),
        displayMedium = style(45, 52, FontWeight.Black),
        displaySmall = style(36, 44, FontWeight.Bold),
        headlineLarge = style(32, 40, FontWeight.Bold),
        headlineMedium = style(28, 36, FontWeight.Bold),
        headlineSmall = style(24, 32, FontWeight.Bold),
        titleLarge = style(22, 28, FontWeight.Bold),
        titleMedium = style(16, 24, FontWeight.SemiBold, 0.15f),
        titleSmall = style(14, 20, FontWeight.SemiBold, 0.1f),
        bodyLarge = style(16, 24, FontWeight.Normal, 0.5f),
        bodyMedium = style(14, 20, FontWeight.Normal, 0.25f),
        bodySmall = style(12, 16, FontWeight.Normal, 0.4f),
        labelLarge = style(14, 20, FontWeight.Medium, 0.1f),
        labelMedium = style(12, 16, FontWeight.Medium, 0.5f),
        labelSmall = style(11, 16, FontWeight.Medium, 0.5f),
    )
}
