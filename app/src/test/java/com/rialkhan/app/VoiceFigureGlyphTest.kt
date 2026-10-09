package com.rialkhan.app

import com.rialkhan.app.ui.components.formatVoiceValue
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B-20 — a voice setting reads the way every other figure in this app reads.
 *
 * The sheet formatted pitch and rate with `String.format` alone, and the two settings rows did it
 * with **no locale at all**, so the phone measured «1.00» above each slider and «زیروبمی 1.0 و سرعت
 * 1.0» on the row (`docs/reports/raw/t22-01-voice-sheet-status.txt`). The un-pinned form is worse
 * than Latin glyphs: on a fa/AR-locale handset `%.1f` answers with Arabic-Indic digits *and* a comma
 * decimal, so one setting renders one way per device.
 *
 * What is pinned here is the glyph and the separator mark, and nothing else. The values themselves,
 * their rounding and the number of decimals each site shows — two beside a slider, one on a settings
 * row — are deliberately unchanged, so a case that only re-rounds a figure could not fail this file.
 *
 * `formatVoiceValue` is `internal`, in the same module and free of Compose state, which is how
 * `PersianGroupingSeparatorTest` already reaches `internal fun rialText`
 * (`app/src/main/java/com/rialkhan/app/ui/components/AdvancedInvoiceCard.kt:546`) on a plain JVM: no
 * Robolectric, no device.
 */
class VoiceFigureGlyphTest {

    /**
     * The figures a slider can actually hold: `1.0` is what the phone measured, `0.5` and `2.0` are
     * `SpeechHelper`'s own range ends -- named here as [SpeechHelper.MinPitch]/[SpeechHelper.MaxPitch]
     * and [SpeechHelper.MinRate]/[SpeechHelper.MaxRate] rather than by line number, because B-40 added
     * lines above them today and a `file:line` citation would have gone quietly false. `1.25` is a
     * value that only reads correctly if both decimal places survive.
     */
    private val figures = listOf(1.0f, 0.5f, 2.0f, 1.25f)

    @Test
    fun noLatinFigureAndNoLatinMarkSurviveAShownVoiceValue() {
        figures.forEach { value ->
            DECIMALS.forEach { decimals ->
                val shown = formatVoiceValue(value, decimals)
                assertFalse("$value at $decimals left a Latin digit -> $shown", shown.any { it in '0'..'9' })
                assertFalse("$value at $decimals left an ASCII dot -> $shown", shown.contains('.'))
                assertFalse("$value at $decimals left a Latin comma -> $shown", shown.contains(','))
                assertFalse("$value at $decimals left an Arabic comma -> $shown", shown.contains('\u060C'))
                assertTrue("$value at $decimals printed no Persian digit -> $shown", shown.any { it in '\u06F0'..'\u06F9' })
                assertTrue("$value at $decimals lost the Persian decimal mark -> $shown", shown.contains(PERSIAN_DECIMAL))
            }
        }
    }

    /** The sheet's own resolution: two decimals, exactly what the slider reads. */
    @Test
    fun theSheetPrintsTwoDecimalsInThePersianSpelling() {
        assertEquals("۱٫۰۰", formatVoiceValue(1.0f))
        assertEquals("\u06F1\u066B\u06F0\u06F0", formatVoiceValue(1.0f))
        assertEquals("\u06F0\u066B\u06F5\u06F0", formatVoiceValue(0.5f))
        assertEquals("\u06F2\u066B\u06F0\u06F0", formatVoiceValue(2.0f))
        assertEquals("\u06F1\u066B\u06F2\u06F5", formatVoiceValue(1.25f))
    }

    /** The settings row's own resolution: one decimal, and the same mark. */
    @Test
    fun theSettingsRowPrintsOneDecimalInThePersianSpelling() {
        assertEquals("\u06F1\u066B\u06F0", formatVoiceValue(1.0f, decimals = 1))
        assertEquals("\u06F0\u066B\u06F5", formatVoiceValue(0.5f, decimals = 1))
        assertEquals("\u06F2\u066B\u06F0", formatVoiceValue(2.0f, decimals = 1))
        // 1.25 is the only figure here whose one-decimal tail depends on a rounding mode, and the
        // rounding is not this rule, so it is checked for its shape and not for its last digit.
        assertEquals(3, formatVoiceValue(1.25f, decimals = 1).length)
    }

    /**
     * The device locale may not reach the machine string.
     *
     * `Locale.US` sits inside the `String.format` and the glyph map runs after it, so the same float
     * answers the same string under a fa handset locale as under the default one. Without the pin the
     * dot itself is the locale's to choose.
     */
    @Test
    fun aPersianDeviceLocaleChangesNothingAboutTheMark() {
        val underDefault = figures.map { value -> DECIMALS.map { decimals -> formatVoiceValue(value, decimals) } }

        val saved = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("fa-IR"))
        try {
            val underPersian = figures.map { value -> DECIMALS.map { decimals -> formatVoiceValue(value, decimals) } }
            assertEquals(
                "the device locale reached the printed figure -> $underDefault vs $underPersian",
                underDefault,
                underPersian,
            )
            underPersian.flatten().forEach { shown ->
                assertEquals("one Persian decimal mark expected in $shown", 1, shown.count { it == PERSIAN_DECIMAL })
            }
        } finally {
            Locale.setDefault(saved)
        }
    }

    private companion object {
        /** U+066B, ARABIC DECIMAL SEPARATOR — the mark an Iranian eye reads as a decimal point. */
        const val PERSIAN_DECIMAL = '\u066B'

        /** The two precisions this app shows, so one case covers both call-site families. */
        val DECIMALS = listOf(1, 2)
    }
}
