package com.rialkhan.app.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

val LocalThemeColors = staticCompositionLocalOf { AppThemeMode.GLASSMORPHISM.night }
val LocalIsDarkTheme = staticCompositionLocalOf { true }
val LocalSurfaceStyle = staticCompositionLocalOf { ThemeSurfaceStyle.GLASS }

/** Corner radii follow DESIGN_SYSTEM.md §1; the brutalist skin overrides them to zero at the card. */
val RialKhanShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(Radius.Small),
    medium = RoundedCornerShape(Radius.Medium),
    large = RoundedCornerShape(Radius.Large),
    extraLarge = RoundedCornerShape(Radius.Card),
)

@Composable
fun RialKhanTheme(
    themeMode: AppThemeMode = AppThemeMode.GLASSMORPHISM,
    dayNight: DayNightMode = DayNightMode.AUTO,
    typographyConfig: AppTypographyConfig = AppTypographyConfig(),
    content: @Composable () -> Unit,
) {
    val isDark = dayNight.resolve(systemIsDark = isSystemInDarkTheme())
    val basePalette = themeMode.paletteFor(isDark)
    val palette = typographyConfig.colorPreference.apply(basePalette)

    // Owner feedback 2026-12-20 — the status bar never belongs to the light day surface. Icons
    // stay white over the dedicated dark strip that MainActivity paints above the app, and only
    // the navigation bar follows the day/night mode.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = !isDark
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                @Suppress("DEPRECATION")
                window.statusBarColor = OledDarkBackground.toArgb()
                @Suppress("DEPRECATION")
                window.navigationBarColor = palette.surfaceVariant.toArgb()
            }
        }
    }

    val colorScheme = if (isDark) {
        darkColorScheme(
            primary = palette.primary,
            onPrimary = palette.onPrimary,
            secondary = palette.secondary,
            onSecondary = palette.onSecondary,
            tertiary = palette.tertiary,
            onTertiary = palette.onTertiary,
            background = palette.background,
            onBackground = palette.onBackground,
            surface = palette.surface,
            onSurface = palette.onSurface,
            surfaceVariant = palette.surfaceVariant,
            onSurfaceVariant = palette.onSurfaceVariant,
            outline = palette.outline,
            error = palette.errorColor,
        )
    } else {
        lightColorScheme(
            primary = palette.primary,
            onPrimary = palette.onPrimary,
            secondary = palette.secondary,
            onSecondary = palette.onSecondary,
            tertiary = palette.tertiary,
            onTertiary = palette.onTertiary,
            background = palette.background,
            onBackground = palette.onBackground,
            surface = palette.surface,
            onSurface = palette.onSurface,
            surfaceVariant = palette.surfaceVariant,
            onSurfaceVariant = palette.onSurfaceVariant,
            outline = palette.outline,
            error = palette.errorColor,
        )
    }

    val typography = createCustomTypography(typographyConfig)

    // Every Material `Text` resolves its family through LocalTextStyle, so publishing the
    // chosen face here re-faces the whole app without touching individual call sites.
    val inheritedStyle = TextStyle(
        fontFamily = typographyConfig.fontFamily,
        fontSize = typography.bodyMedium.fontSize,
        color = palette.onSurface,
    )

    CompositionLocalProvider(
        LocalThemeColors provides palette,
        LocalIsDarkTheme provides isDark,
        LocalSurfaceStyle provides themeMode.style,
        LocalFontScale provides typographyConfig.scale,
        LocalAppTypography provides typographyConfig,
        LocalTextStyle provides inheritedStyle,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = RialKhanShapes,
            content = content,
        )
    }
}

/** Resolves the hosting [Activity] through any [ContextWrapper] chain the Compose tree sits in. */
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
