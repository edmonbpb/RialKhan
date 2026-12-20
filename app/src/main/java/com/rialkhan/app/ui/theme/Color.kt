package com.rialkhan.app.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/* -------------------------------------------------------------------------- */
/*  Ergonomic light tokens — DESIGN_SYSTEM.md §2.1                             */
/* -------------------------------------------------------------------------- */

val ErgonomicLightBackground = Color(0xFFE6ECF2)
val ErgonomicLightCard = Color(0xFFF6F8FA)
val ErgonomicLightBorder = Color(0xFFCBD5E1)
val ErgonomicLightText = Color(0xFF0F172A)
val ErgonomicLightTextSecondary = Color(0xFF334155)
val ErgonomicLightPrimary = Color(0xFF0F766E)

/* -------------------------------------------------------------------------- */
/*  Deep dark OLED tokens — DESIGN_SYSTEM.md §2.2                              */
/* -------------------------------------------------------------------------- */

val OledDarkBackground = Color(0xFF0A0F1D)
val DarkCardTop = Color(0xFF1E293B)
val DarkCardBottom = Color(0xFF0F172A)
val DarkGlassBorder = Color(0x40FFFFFF)
val DarkTextPrimary = Color(0xFFF8FAFC)
val DarkTextSecondary = Color(0xFF94A3B8)
val OledDarkPrimary = Color(0xFF2DD4BF)

/* -------------------------------------------------------------------------- */
/*  Semantic feedback colours                                                  */
/* -------------------------------------------------------------------------- */

val SanctionAlertRed = Color(0xFFEF4444)
val SanctionAlertRedSoft = Color(0xFFFCA5A5)
val ConnectionSuccessGreen = Color(0xFF10B981)
val ConnectionSuccessGreenSoft = Color(0xFF6EE7B7)
val WarningAmber = Color(0xFFF59E0B)
val CandidateHighlightViolet = Color(0xFF8B5CF6)

/* -------------------------------------------------------------------------- */
/*  Theme accent hues (shared by both day and night variants)                  */
/* -------------------------------------------------------------------------- */

val TealGlassDarkAccent = Color(0xFF2DD4BF)
val TealGlassLightAccent = Color(0xFF0F766E)
val IndigoSoftDarkAccent = Color(0xFF818CF8)
val IndigoSoftLightAccent = Color(0xFF4F46E5)
val CyberNeonCyan = Color(0xFF00E5FF)
val CyberNeonMagenta = Color(0xFFFF2D95)
val ObsidianGoldAccent = Color(0xFFFFD166)
val ObsidianGoldLightAccent = Color(0xFFA16207)
val BrutalistInk = Color(0xFF000000)
val BrutalistLime = Color(0xFFBEF264)
val BrutalistOrange = Color(0xFFFF6B00)
val SwissSignalRed = Color(0xFFDC2626)
val HeritageTurquoise = Color(0xFF17BEBB)
val HeritageLapis = Color(0xFF1E3A8A)
val HeritageGold = Color(0xFFC8A227)
val AuroraViolet = Color(0xFFA855F7)
val AuroraTeal = Color(0xFF22D3EE)

/**
 * Every visual signature the [GlassCard] contract in DESIGN_SYSTEM.md §4.1 must render.
 * The style is a property of the theme, never of the individual call site, so switching
 * the skin restyles every card in the app at once.
 */
enum class ThemeSurfaceStyle {
    /** Frosted panels, soft elevation, gradient light border. */
    GLASS,

    /** Physical embossing: light shadow top-start, dark shadow bottom-end. */
    NEO_SOFT,

    /** Zero blur, hard `Offset(5.dp, 5.dp)` drop shadow, 2.dp black stroke. */
    BRUTAL,

    /** Absolute flatness: no shadow at all, typography carries the hierarchy. */
    FLAT,

    /** Dark field with additive glow around accents. */
    NEON,

    /** Layered colour wash instead of a single accent. */
    AURORA,
}

/**
 * One complete colour scheme for one theme in one day/night state.
 * A theme always owns two of these — `night` and `day` — never one.
 */
data class ThemeColors(
    val isDark: Boolean,
    val style: ThemeSurfaceStyle,
    val primary: Color,
    val onPrimary: Color,
    val secondary: Color,
    val onSecondary: Color,
    val tertiary: Color,
    val onTertiary: Color,
    val background: Color,
    val onBackground: Color,
    val surface: Color,
    val onSurface: Color,
    val surfaceVariant: Color,
    val onSurfaceVariant: Color,
    val outline: Color,
    val cardBorder: Color,
    val glassBackground: Color,
    val glassBorder: Color,
    val glassHighlight: Color,
    val shadowColor: Color,
    val backgroundGradient: Brush,
    val errorColor: Color = if (isDark) SanctionAlertRedSoft else SanctionAlertRed,
    val successColor: Color = if (isDark) ConnectionSuccessGreenSoft else ConnectionSuccessGreen,
    val warningColor: Color = WarningAmber,
)

internal fun nightTheme(
    style: ThemeSurfaceStyle,
    primary: Color,
    secondary: Color,
    tertiary: Color,
    background: Color = OledDarkBackground,
    surfaceTop: Color = DarkCardTop,
    surfaceBottom: Color = DarkCardBottom,
    textPrimary: Color = DarkTextPrimary,
    textSecondary: Color = DarkTextSecondary,
): ThemeColors = ThemeColors(
    isDark = true,
    style = style,
    primary = primary,
    onPrimary = background,
    secondary = secondary,
    onSecondary = background,
    tertiary = tertiary,
    onTertiary = background,
    background = background,
    onBackground = textPrimary,
    surface = surfaceTop,
    onSurface = textPrimary,
    surfaceVariant = surfaceBottom,
    onSurfaceVariant = textSecondary,
    outline = textSecondary.copy(alpha = 0.45f),
    cardBorder = DarkGlassBorder,
    glassBackground = surfaceTop.copy(alpha = 0.60f),
    glassBorder = tertiary.copy(alpha = 0.30f),
    glassHighlight = Color.White.copy(alpha = 0.14f),
    shadowColor = Color.Black.copy(alpha = 0.55f),
    backgroundGradient = Brush.verticalGradient(
        listOf(background, surfaceBottom.copy(alpha = 0.9f), surfaceTop.copy(alpha = 0.55f), background)
    ),
)

internal fun dayTheme(
    style: ThemeSurfaceStyle,
    primary: Color,
    secondary: Color,
    tertiary: Color,
    background: Color = ErgonomicLightBackground,
    card: Color = ErgonomicLightCard,
    ink: Color = ErgonomicLightText,
    inkSecondary: Color = ErgonomicLightTextSecondary,
    border: Color = ErgonomicLightBorder,
    surfaceTint: Color = Color(0xFFDCE4ED),
): ThemeColors = ThemeColors(
    isDark = false,
    style = style,
    primary = primary,
    onPrimary = Color.White,
    secondary = secondary,
    onSecondary = Color.White,
    tertiary = tertiary,
    onTertiary = Color.White,
    background = background,
    onBackground = ink,
    surface = card,
    onSurface = ink,
    surfaceVariant = surfaceTint,
    onSurfaceVariant = inkSecondary,
    outline = border,
    cardBorder = border,
    glassBackground = card.copy(alpha = 0.82f),
    glassBorder = border,
    glassHighlight = Color.White.copy(alpha = 0.55f),
    shadowColor = ink.copy(alpha = 0.10f),
    backgroundGradient = Brush.verticalGradient(
        listOf(background, surfaceTint.copy(alpha = 0.9f), Color(0xFFE7EDF5))
    ),
)
