package com.rialkhan.app.domain.money

/**
 * The outcome of one pre-invoice pass (PRD.md §4.2 «کارت پیش‌فاکتور پیشرفته»).
 *
 * Only exact Rial integers are stored. Every Toman figure is a read-time view of its own Rial
 * figure, so the two units shown side by side in the card can never disagree with each other
 * and the 10× unit error this product exists to prevent cannot be introduced here.
 *
 * The Rial arithmetic stays authoritative: a Rial amount that is not a multiple of 10 keeps its
 * odd residue in [finalRemainderRial] (the «نیم‌تومان» half) instead of rounding it away.
 */
data class InvoiceTotals(
    val baseRial: Long,
    val discountPercent: Int,
    val discountRial: Long,
    val netAfterDiscountRial: Long,
    val vatApplied: Boolean,
    val vatRatePercent: Int,
    val vatRial: Long,
    val finalRial: Long,
) {
    val baseToman: Long get() = baseRial / 10L
    val discountToman: Long get() = discountRial / 10L
    val netAfterDiscountToman: Long get() = netAfterDiscountRial / 10L
    val vatToman: Long get() = vatRial / 10L
    val finalToman: Long get() = finalRial / 10L

    /** The Rial left under the whole-Toman figure (0..9). */
    val finalRemainderRial: Long get() = finalRial % 10L
}

/**
 * Pure integer arithmetic behind the advanced invoice card. Zero Android imports so it runs in a
 * plain JVM unit test.
 *
 * ORDER OF OPERATIONS. Iranian VAT law taxes the amount *after* the discount, so the discount is
 * taken first and the tax is computed on [InvoiceTotals.netAfterDiscountRial], never on the base.
 *
 * ROUNDING. Half-up, but applied at the Rial level only, and never independently per line:
 * [InvoiceTotals.finalRial] is built from the already-rounded parts
 * (`netAfterDiscountRial + vatRial`, where `netAfterDiscountRial = baseRial - discountRial`), so
 * the identity `finalRial == baseRial - discountRial + vatRial` holds by construction for every
 * input rather than only when the rounding happens to agree.
 *
 * GUARDS (chosen behaviour and why):
 * - Percentages outside 0..100 are **rejected**, not clamped. Silently turning «۱۵۰» into «۱۰۰» or
 *   «-۲۰» into «۰» would print a total that disagrees with the number the user typed, which is the
 *   exact failure class the app is built to avoid; the card validates the field and shows a notice
 *   instead. Negative base amounts are rejected for the same reason.
 * - Base amounts above [MaxSupportedBaseRial] are rejected. The discount and the tax are each at
 *   most the amount they are taken on, so that ceiling keeps `netAfterDiscountRial + vatRial`
 *   clear of a `Long` overflow while still sitting above the 15 digits the manual keypad can type.
 * - No `Double` touches money anywhere in this file: [roundHalfUpPercentOf] splits the division by
 *   100 before the multiplication so even a `Long.MAX_VALUE` base never overflows.
 */
object InvoiceMath {

    /** The statutory Iranian value-added tax rate. */
    const val DefaultVatRatePercent: Int = 10

    const val MinPercent: Int = 0
    const val MaxPercent: Int = 100

    /** 10^18 Rial: the top of the written-word range the app can spell. */
    const val MaxSupportedBaseRial: Long = 1_000_000_000_000_000_000L

    /**
     * @param baseRial invoice amount before discount, in Rial (the app's internal unit)
     * @param discountPercent 0..100, otherwise the call is rejected
     * @param applyVat whether value-added tax is charged
     * @param vatRatePercent 0..100, defaults to the statutory 10
     */
    fun calculate(
        baseRial: Long,
        discountPercent: Int = 0,
        applyVat: Boolean,
        vatRatePercent: Int = DefaultVatRatePercent,
    ): InvoiceTotals {
        require(baseRial >= 0L) { "Base amount in Rials must be non-negative: $baseRial" }
        require(baseRial <= MaxSupportedBaseRial) {
            "Base amount in Rials is beyond the supported ceiling ($MaxSupportedBaseRial): $baseRial"
        }
        requirePercent(discountPercent, "discount")
        requirePercent(vatRatePercent, "vat")

        val discountRial = roundHalfUpPercentOf(baseRial, discountPercent)
        // تخفیف پیش از مالیات کسر می‌شود؛ مبنای محاسبه ارزش افزوده، مبلغ خالص فاکتور است.
        val netAfterDiscountRial = baseRial - discountRial
        val vatRial = if (applyVat) roundHalfUpPercentOf(netAfterDiscountRial, vatRatePercent) else 0L

        return InvoiceTotals(
            baseRial = baseRial,
            discountPercent = discountPercent,
            discountRial = discountRial,
            netAfterDiscountRial = netAfterDiscountRial,
            vatApplied = applyVat,
            vatRatePercent = vatRatePercent,
            vatRial = vatRial,
            finalRial = netAfterDiscountRial + vatRial,
        )
    }

    /**
     * `baseRial × percent ÷ 100` rounded half-up, in exact integer Rial.
     *
     * Dividing by 100 before multiplying keeps the product at or below [baseRial] (percent ≤ 100),
     * so no input in the supported range can overflow `Long` the way `baseRial * percent` would.
     */
    fun roundHalfUpPercentOf(baseRial: Long, percent: Int): Long {
        require(baseRial >= 0L) { "Amount in Rials must be non-negative: $baseRial" }
        requirePercent(percent, "percent")

        val hundreds = baseRial / 100L
        val residue = baseRial % 100L
        val tailRial = residue * percent
        return hundreds * percent + (tailRial + 50L) / 100L
    }

    private fun requirePercent(percent: Int, name: String) {
        require(percent in MinPercent..MaxPercent) {
            "$name percent must be within $MinPercent..$MaxPercent: $percent"
        }
    }
}
