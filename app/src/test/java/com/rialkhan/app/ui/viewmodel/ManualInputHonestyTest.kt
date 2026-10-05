package com.rialkhan.app.ui.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T-5 — what the manual converter does with input it cannot read.
 *
 * The converter used to write `PersianNumberUtil.parseAmount(raw) ?: 0L`, so un-readable text and a
 * figure beyond `Long` both arrived as a real zero and the screen answered «صفر تومان تمام» — the
 * same sentence a genuine zero produces. In an app whose entire purpose is that a number on screen
 * means exactly one thing, a plausible zero invented out of garbage is the worst answer it can give.
 * [readManualInput] is the decision that replaced it, and it is Android-free on purpose so this file
 * can pin it down without a device, a ViewModel or Robolectric.
 */
class ManualInputHonestyTest {

    // ================================================================
    // The refusal path: garbage is a refusal, never a zero.
    // ================================================================
    @Test
    fun lettersAreRefusedAndDoNotBecomeZero() {
        val reading = readManualInput("abc", isInputRial = true)

        assertTrue(
            "un-parseable text must be refused, got $reading",
            reading is ManualInputReading.Unreadable,
        )
        assertNotEquals(
            "a refusal must not be indistinguishable from a typed zero",
            ManualInputReading.Accepted(0L),
            reading,
        )
    }

    @Test
    fun aUnitWordWithNoDigitsIsRefused() {
        // parseAmount strips «ریال»/«تومان» and is left with nothing to read.
        assertTrue(readManualInput(RIAL_WORD, isInputRial = true) is ManualInputReading.Unreadable)
        assertTrue(readManualInput(TOMAN_WORD, isInputRial = false) is ManualInputReading.Unreadable)
    }

    @Test
    fun groupedDigitsReadAtTheirOwnValue() {
        // The engine's parser is deliberately forgiving about labels and separators; what it may not
        // do is hand back a number the text does not contain.
        val reading = readManualInput("1,250,000", isInputRial = true)

        assertEquals(ManualInputReading.Accepted(1_250_000L), reading)
    }

    @Test
    fun persianDigitsReadTheSameAsLatinOnes() {
        // «۱۲۵۰» typed on a Persian keyboard is the same amount as "1250"; reading it as zero (or
        // failing to read it) is the 10x/1000x class of error.
        val persian = readManualInput("۱۲۵۰", isInputRial = true)

        assertEquals(ManualInputReading.Accepted(1_250L), persian)
    }

    // ================================================================
    // The blank field: no answer, and no complaint either.
    // ================================================================
    @Test
    fun blankInputIsEmptyRatherThanAFailure() {
        assertEquals(ManualInputReading.Empty, readManualInput("", isInputRial = true))
        assertEquals(ManualInputReading.Empty, readManualInput("   ", isInputRial = false))
    }

    @Test
    fun aTypedZeroIsAnAcceptedZeroAndNotAnEmptyField() {
        // The distinction matters: «۰» is an answer the user gave, the blank is the absence of one,
        // and neither may be produced out of text that says nothing.
        assertEquals(ManualInputReading.Accepted(0L), readManualInput("0", isInputRial = true))
    }

    // ================================================================
    // The unit toggle, and the two arithmetic holes it used to open.
    // ================================================================
    @Test
    fun tomanInputIsWidenedToRialOnce() {
        assertEquals(
            ManualInputReading.Accepted(12_500L),
            readManualInput("1250", isInputRial = false),
        )
    }

    @Test
    fun rialInputIsPassedThroughUntouched() {
        assertEquals(
            ManualInputReading.Accepted(1250L),
            readManualInput("1250", isInputRial = true),
        )
    }

    @Test
    fun aTomanFigureThatWouldOverflowIsRefusedInsteadOfWrappingAround() {
        // `parsed * 10L` used to run unchecked: past Long.MAX_VALUE / 10 it came back negative and
        // reached convertRialToToman's own `require`, i.e. a crash inside the converter.
        val huge = "9223372036854775807" // Long.MAX_VALUE, and parseable

        assertTrue(
            "19 digits on the Toman setting must be refused, not multiplied",
            readManualInput(huge, isInputRial = false) is ManualInputReading.OutOfRange,
        )
        assertEquals(
            "the same digits are fine when they are already Rial",
            ManualInputReading.Accepted(Long.MAX_VALUE),
            readManualInput(huge, isInputRial = true),
        )
    }

    @Test
    fun aNegativeFigureIsRefusedInsteadOfReachingTheEngine() {
        assertTrue(readManualInput("-500", isInputRial = true) is ManualInputReading.OutOfRange)
    }

    // ================================================================
    // The messages the screen shows.
    // ================================================================
    @Test
    fun theTwoRefusalsSayDifferentThings() {
        assertTrue(ManualInputUnreadableFa.isNotBlank())
        assertTrue(ManualInputOutOfRangeFa.isNotBlank())
        assertNotEquals(ManualInputUnreadableFa, ManualInputOutOfRangeFa)
    }

    @Test
    fun theRefusalMessagesArePersianAndCarryNoDigits() {
        // The reason is prose the user reads, not a number: a digit in it could be mistaken for part
        // of an amount, which is the ambiguity this whole screen is built to remove.
        for (message in listOf(ManualInputUnreadableFa, ManualInputOutOfRangeFa)) {
            assertTrue(
                "expected Persian text, got $message",
                message.any { it in '\u0600'..'\u06FF' },
            )
            assertTrue(
                "a refusal must not contain a Latin digit: $message",
                message.none { it in '0'..'9' },
            )
        }
    }

    private companion object {
        private const val RIAL_WORD = "\u0631\u06CC\u0627\u0644" // «ریال»
        private const val TOMAN_WORD = "\u062A\u0648\u0645\u0627\u0646" // «تومان»
    }
}
