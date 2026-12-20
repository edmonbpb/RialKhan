package com.rialkhan.app.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * The eight product skins required by DESIGN_SYSTEM.md §3 and PRD.md §4.5.
 * Each owns an independent night and day scheme — a skin is never a single palette.
 */
enum class AppThemeMode(
    val titleFa: String,
    val subtitleFa: String,
    val style: ThemeSurfaceStyle,
    val night: ThemeColors,
    val day: ThemeColors,
) {
    GLASSMORPHISM(
        titleFa = "شیشه‌ای مات",
        subtitleFa = "پنل‌های سَرمه‌ای با هاله‌های نوری شناور، پوسته پیش‌فرض",
        style = ThemeSurfaceStyle.GLASS,
        night = nightTheme(
            style = ThemeSurfaceStyle.GLASS,
            primary = TealGlassDarkAccent,
            secondary = AuroraTeal,
            tertiary = Color(0xFF7DD3FC),
        ),
        day = dayTheme(
            style = ThemeSurfaceStyle.GLASS,
            primary = TealGlassLightAccent,
            secondary = Color(0xFF0369A1),
            tertiary = Color(0xFF0891B2),
        ),
    ),
    NEUMORPHISM(
        titleFa = "نرم‌برجسته لمسی",
        subtitleFa = "کلیدهای فیزیکی با سایهٔ دوگانهٔ روشن و تیره",
        style = ThemeSurfaceStyle.NEO_SOFT,
        night = nightTheme(
            style = ThemeSurfaceStyle.NEO_SOFT,
            primary = IndigoSoftDarkAccent,
            secondary = Color(0xFFF472B6),
            tertiary = Color(0xFF38BDF8),
            background = Color(0xFF141625),
            surfaceTop = Color(0xFF1B1E30),
            surfaceBottom = Color(0xFF0E1019),
        ),
        day = dayTheme(
            style = ThemeSurfaceStyle.NEO_SOFT,
            primary = IndigoSoftLightAccent,
            secondary = Color(0xFFDB2777),
            tertiary = Color(0xFF0284C7),
            background = Color(0xFFE9EDF4),
            surfaceTint = Color(0xFFDFE5EF),
        ),
    ),
    CYBERPUNK(
        titleFa = "سایبرپانک نئونی",
        subtitleFa = "تاریکی مطلق با نئون فیروزه‌ای و صورتی سایبری",
        style = ThemeSurfaceStyle.NEON,
        night = nightTheme(
            style = ThemeSurfaceStyle.NEON,
            primary = CyberNeonCyan,
            secondary = CyberNeonMagenta,
            tertiary = Color(0xFFA855F7),
            background = Color(0xFF05060E),
            surfaceTop = Color(0xFF0B1120),
            surfaceBottom = Color(0xFF070A14),
        ),
        day = dayTheme(
            style = ThemeSurfaceStyle.NEON,
            primary = Color(0xFF0891B2),
            secondary = Color(0xFFC026D3),
            tertiary = Color(0xFF7C3AED),
            background = Color(0xFFF3E8FF),
            surfaceTint = Color(0xFFE9D5FF),
        ),
    ),
    OBSIDIAN_GOLD(
        titleFa = "لوکس آبنوس و طلا",
        subtitleFa = "مشکی فاخر با رگه‌های طلای عیار بالا",
        style = ThemeSurfaceStyle.GLASS,
        night = nightTheme(
            style = ThemeSurfaceStyle.GLASS,
            primary = ObsidianGoldAccent,
            secondary = Color(0xFFD4AF37),
            tertiary = Color(0xFFF5E6B8),
            background = Color(0xFF0B0B0D),
            surfaceTop = Color(0xFF17171B),
            surfaceBottom = Color(0xFF0F0F12),
        ),
        day = dayTheme(
            style = ThemeSurfaceStyle.GLASS,
            primary = ObsidianGoldLightAccent,
            secondary = Color(0xFF854D0E),
            tertiary = Color(0xFFB45309),
            background = Color(0xFFF2ECE0),
            card = Color(0xFFF8F4EA),
            surfaceTint = Color(0xFFF3EAD8),
        ),
    ),
    NEO_BRUTALISM(
        titleFa = "نئوبروتالیسم",
        subtitleFa = "سایه‌های هندسی تیز، خطوط ضخیم مشکی و رنگ بی‌واسطه",
        style = ThemeSurfaceStyle.BRUTAL,
        night = nightTheme(
            style = ThemeSurfaceStyle.BRUTAL,
            primary = BrutalistLime,
            secondary = CyberNeonCyan,
            tertiary = BrutalistOrange,
            background = Color(0xFF0D0D0F),
            surfaceTop = Color(0xFF1A1A1E),
            surfaceBottom = Color(0xFF111114),
        ),
        day = dayTheme(
            style = ThemeSurfaceStyle.BRUTAL,
            primary = Color(0xFF4D7C0F),
            secondary = Color(0xFF0E7490),
            tertiary = Color(0xFFC2410C),
            background = Color(0xFFF2ECCB),
            card = Color(0xFFFCF5DD),
            border = BrutalistInk,
            surfaceTint = Color(0xFFFDF0B9),
        ),
    ),
    SWISS_MINIMAL(
        titleFa = "مینیمال سوئیسی",
        subtitleFa = "حذف کامل سایه‌ها؛ ارقام و تایپوگرافی همه‌چیز هستند",
        style = ThemeSurfaceStyle.FLAT,
        night = nightTheme(
            style = ThemeSurfaceStyle.FLAT,
            primary = Color(0xFFF8FAFC),
            secondary = Color(0xFF94A3B8),
            tertiary = SwissSignalRed,
            background = Color(0xFF09090B),
            surfaceTop = Color(0xFF131316),
            surfaceBottom = Color(0xFF0D0D10),
        ),
        day = dayTheme(
            style = ThemeSurfaceStyle.FLAT,
            primary = Color(0xFF111114),
            secondary = Color(0xFF52525B),
            tertiary = SwissSignalRed,
            background = Color(0xFFE9ECEF),
            card = Color(0xFFF6F8FA),
            surfaceTint = Color(0xFFF1F1F1),
        ),
    ),
    PERSIAN_HERITAGE(
        titleFa = "میراث کهن ایران",
        subtitleFa = "فیروزهٔ نیشابور، لاجورد و طلای سنتی کاشی‌کاری اصفهان",
        style = ThemeSurfaceStyle.AURORA,
        night = nightTheme(
            style = ThemeSurfaceStyle.AURORA,
            primary = HeritageTurquoise,
            secondary = Color(0xFF60A5FA),
            tertiary = HeritageGold,
            background = Color(0xFF06121C),
            surfaceTop = Color(0xFF0C2233),
            surfaceBottom = Color(0xFF081824),
        ),
        day = dayTheme(
            style = ThemeSurfaceStyle.AURORA,
            primary = Color(0xFF0E7490),
            secondary = HeritageLapis,
            tertiary = Color(0xFFA16207),
            background = Color(0xFFE6EFF2),
            surfaceTint = Color(0xFFDCEEF3),
        ),
    ),
    COSMIC_AURORA(
        titleFa = "آئورورا کیهانی",
        subtitleFa = "شفق قطبی ارغوانی و فیروزه‌ای در پس‌زمینهٔ کهکشانی",
        style = ThemeSurfaceStyle.AURORA,
        night = nightTheme(
            style = ThemeSurfaceStyle.AURORA,
            primary = AuroraViolet,
            secondary = AuroraTeal,
            tertiary = Color(0xFFF472B6),
            background = Color(0xFF0A0616),
            surfaceTop = Color(0xFF1A1030),
            surfaceBottom = Color(0xFF120A22),
        ),
        day = dayTheme(
            style = ThemeSurfaceStyle.AURORA,
            primary = Color(0xFF7C3AED),
            secondary = Color(0xFF0891B2),
            tertiary = Color(0xFFDB2777),
            background = Color(0xFFEDE9FA),
            surfaceTint = Color(0xFFEDE9FE),
        ),
    );

    fun paletteFor(dark: Boolean): ThemeColors = if (dark) night else day
}

/** PRD.md §4.5 — the three-state day/night switch, independent of the skin. */
enum class DayNightMode(val titleFa: String, val subtitleFa: String) {
    AUTO("خودکار (سیستم)", "پیروی از حالت روز و شب سیستم‌عامل اندروید"),
    DARK("شب (Dark OLED)", "پس‌زمینهٔ عمیق مخصوص نمایشگرهای آمولد"),
    LIGHT("روز (ارگونومیک)", "خاکستری نرم با کارت‌های سفید و کنتراست خوانا"),
}

fun DayNightMode.resolve(systemIsDark: Boolean): Boolean = when (this) {
    DayNightMode.AUTO -> systemIsDark
    DayNightMode.DARK -> true
    DayNightMode.LIGHT -> false
}

fun getThemePalette(mode: AppThemeMode, dark: Boolean = false): ThemeColors = mode.paletteFor(dark)

/** Aurora skins replace the flat wash with a two-hue diagonal field. */
fun ThemeColors.withAuroraOverlay(violet: Color, teal: Color): ThemeColors = copy(
    backgroundGradient = Brush.verticalGradient(listOf(background, violet.copy(alpha = 0.18f), teal.copy(alpha = 0.14f))),
)
