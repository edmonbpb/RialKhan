package com.rialkhan.app.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.pow

/**
 * DESIGN_SYSTEM.md §2-3 and TASKS.md §4.3 — the eight skins must each carry an independent
 * night and day scheme, and the ergonomic tokens must be the literal values the spec pins.
 */
class ThemeContractTest {

    @Test
    fun exposesExactlyTheEightDocumentedSkins() {
        val expected = setOf(
            "GLASSMORPHISM", "NEUMORPHISM", "CYBERPUNK", "OBSIDIAN_GOLD",
            "NEO_BRUTALISM", "SWISS_MINIMAL", "PERSIAN_HERITAGE", "COSMIC_AURORA",
        )
        assertEquals(expected, AppThemeMode.entries.map { it.name }.toSet())
    }

    @Test
    fun everySkinOwnsDistinctNightAndDaySchemes() {
        AppThemeMode.entries.forEach { mode ->
            assertTrue("${mode.name} night must be dark", mode.night.isDark)
            assertTrue("${mode.name} day must be light", !mode.day.isDark)
            assertNotEquals(
                "${mode.name} needs two different schemes",
                mode.night.background,
                mode.day.background,
            )
            assertNotEquals(mode.night.onSurface, mode.day.onSurface)
        }
    }

    @Test
    fun paletteForSelectsTheRequestedHalfOfDay() {
        val mode = AppThemeMode.GLASSMORPHISM
        assertEquals(mode.night, mode.paletteFor(dark = true))
        assertEquals(mode.day, mode.paletteFor(dark = false))
    }

    /** DESIGN_SYSTEM.md §2.1 — the ergonomic daylight tokens that prevent glare. */
    @Test
    fun glassMorphismDayUsesTheErgonomicTokens() {
        val day = AppThemeMode.GLASSMORPHISM.day
        assertEquals(Color(0xFFE6ECF2), day.background)
        assertEquals(Color(0xFFF6F8FA), day.surface)
        assertEquals(Color(0xFFCBD5E1), day.cardBorder)
        assertEquals(Color(0xFF0F172A), day.onSurface)
        assertEquals(Color(0xFF334155), day.onSurfaceVariant)
        assertEquals(Color(0xFF0F766E), day.primary)
    }

    /** Owner feedback 2026-12-20 — Day mode must never burn the eye with harsh pure-white surfaces. */
    @Test
    fun dayThemesAvoidHarshPureWhiteSurfaces() {
        AppThemeMode.entries.forEach { mode ->
            val day = mode.day
            assertNotEquals("${mode.name} day background must not be pure white", Color.White, day.background)
            assertNotEquals("${mode.name} day surface must not be pure white", Color.White, day.surface)
            val bgLuminance = luminance(day.background)
            assertTrue(
                "${mode.name} day background luminance $bgLuminance exceeds 0.90",
                bgLuminance <= 0.90f,
            )
            val surfaceLuminance = luminance(day.surface)
            assertTrue(
                "${mode.name} day surface luminance $surfaceLuminance exceeds 0.96",
                surfaceLuminance <= 0.96f,
            )
        }
    }

    /** Owner feedback 2026-12-20 — the status bar is never part of the light day surface. */
    @Test
    fun statusBarIsExcludedFromDayThemeAndKeepsWhiteIcons() {
        val themeSource = sourceOf("app/src/main/java/com/rialkhan/app/ui/theme/Theme.kt")
        val activitySource = sourceOf("app/src/main/java/com/rialkhan/app/MainActivity.kt")

        assertTrue(
            "Theme.kt must keep the status bar icons white in both day and night",
            themeSource.contains("isAppearanceLightStatusBars = false"),
        )
        assertTrue(
            "Theme.kt must paint the navigation bar from the matching surface variant palette",
            themeSource.contains("window.navigationBarColor = palette.surfaceVariant.toArgb()"),
        )
        assertTrue(
            "MainActivity.kt must paint a dark strip under the status bar above all content",
            activitySource.contains("windowInsetsTopHeight(WindowInsets.statusBars)"),
        )
        assertTrue(
            "the status bar strip must use the dark OLED background, not the day surface",
            activitySource.contains(".background(OledDarkBackground)"),
        )
        val topBarSource = activitySource.substringAfter("fun RialKhanTopBar()", "")
        assertTrue(
            "RialKhanTopBar must not add its own status bar inset on top of the dark strip",
            topBarSource.contains("windowInsets = WindowInsets(0.dp)"),
        )
    }

    private fun sourceOf(relativePath: String): String {
        val found = listOf(File(""), File("app"), File(".."), File("../app"), File("../../app"))
            .map { File(it, relativePath) }
            .firstOrNull { it.isFile }
            ?: throw AssertionError("could not find $relativePath from ${File("").absolutePath}")
        return found.readText()
    }

    /** DESIGN_SYSTEM.md §2.2 — the deep OLED night tokens. */
    @Test
    fun glassMorphismNightUsesTheOledTokens() {
        val night = AppThemeMode.GLASSMORPHISM.night
        assertEquals(Color(0xFF0A0F1D), night.background)
        assertEquals(Color(0xFFF8FAFC), night.onSurface)
        assertEquals(Color(0xFF94A3B8), night.onSurfaceVariant)
        assertEquals(Color(0xFF2DD4BF), night.primary)
    }

    @Test
    fun dayAndNightResolveFollowTheThreeStateSwitch() {
        assertTrue(DayNightMode.DARK.resolve(systemIsDark = false))
        assertTrue(!DayNightMode.LIGHT.resolve(systemIsDark = true))
        assertTrue(DayNightMode.AUTO.resolve(systemIsDark = true))
        assertTrue(!DayNightMode.AUTO.resolve(systemIsDark = false))
    }

    @Test
    fun everySkinMapsToASurfaceStyleTheCardCanRender() {
        val styles = AppThemeMode.entries.map { it.style }.toSet()
        assertTrue(
            "the skins must spread across more than one rendering style",
            styles.size >= 4,
        )
        assertTrue(styles.contains(ThemeSurfaceStyle.BRUTAL))
        assertTrue(styles.contains(ThemeSurfaceStyle.NEO_SOFT))
        assertTrue(styles.contains(ThemeSurfaceStyle.FLAT))
        assertTrue(styles.contains(ThemeSurfaceStyle.GLASS))
    }

    /** Contrast floor from TEST_PLAN.md §4.1 (WCAG AA against the card surface). */
    @Test
    fun dayTextKeepsAnAvailableContrastRatio() {
        AppThemeMode.entries.forEach { mode ->
            val ratio = contrastRatio(mode.day.onSurface, mode.day.surface)
            assertTrue(
                "${mode.name} day text ratio $ratio is below 4.5:1",
                ratio >= 4.5,
            )
        }
    }

    private fun contrastRatio(foreground: Color, background: Color): Float {
        val l1 = luminance(foreground)
        val l2 = luminance(background)
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    private fun luminance(color: Color): Float {
        fun channel(value: Float): Float =
            if (value <= 0.03928f) value / 12.92f else ((value + 0.055f) / 1.055f).pow(2.4f)
        return 0.2126f * channel(color.red) + 0.7152f * channel(color.green) + 0.0722f * channel(color.blue)
    }
}

/** TASKS.md §4.2 and SPEC.md §5.2 — the typography scale contract. */
class TypographyConfigTest {

    @Test
    fun offersTheFourDocumentedSteps() {
        assertEquals(
            listOf(0.88f, 1.00f, 1.15f, 1.30f),
            AppFontSize.entries.map { it.scale },
        )
    }

    @Test
    fun mapsAnySliderValueToTheNearestAllowedStep() {
        assertEquals(AppFontSize.COMPACT, AppFontSize.fromScale(0.80f))
        assertEquals(AppFontSize.STANDARD, AppFontSize.fromScale(1.05f))
        assertEquals(AppFontSize.LARGE, AppFontSize.fromScale(1.13f))
        assertEquals(AppFontSize.EXTRA_LARGE, AppFontSize.fromScale(1.9f))
    }

    @Test
    fun everySkinIsReachableThroughTheFontPicker() {
        assertEquals(5, AppFontFamily.entries.size)
        assertEquals(
            setOf("VAZIRMATN", "MARKAZI_TEXT", "RUBIK", "SYSTEM", "MONOSPACE"),
            AppFontFamily.entries.map { it.name }.toSet(),
        )
    }

    @Test
    fun platformFallbacksDeclareNoBundledResource() {
        assertTrue(AppFontFamily.SYSTEM.regularRes == 0)
        assertTrue(AppFontFamily.MONOSPACE.regularRes == 0)
        assertTrue(AppFontFamily.VAZIRMATN.regularRes != 0)
    }

    @Test
    fun fiveTextColourPalettesAreOffered() {
        assertEquals(5, AppFontColorPreference.entries.size)
        val night = AppThemeMode.GLASSMORPHISM.night
        assertSame(
            "the default preference must hand back the skin's own colours untouched",
            night,
            AppFontColorPreference.THEME_DEFAULT.apply(night),
        )
    }

    @Test
    fun colourPreferenceOverridesDoNotLeaveTextInvisible() {
        AppFontColorPreference.entries.forEach { preference ->
            val night = preference.apply(AppThemeMode.GLASSMORPHISM.night)
            val day = preference.apply(AppThemeMode.GLASSMORPHISM.day)
            assertNotEquals("night ${preference.name}", night.onSurface, day.onSurface)
        }
    }
}
