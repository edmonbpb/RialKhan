package com.rialkhan.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.rialkhan.app.domain.engine.PersianNumberUtil
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.theme.MinTouchTarget
import com.rialkhan.app.ui.theme.Radius
import com.rialkhan.app.ui.theme.Space
import com.rialkhan.app.ui.theme.fs

/**
 * One tile of the quick-amount dashboard.
 *
 * The label is spoken in Toman — that is how a price is quoted at the till — while the amount the
 * app stores internally is Rial. [rialAmount] is therefore **derived** as `toman × 10` instead of
 * being typed next to the label: a hand-written zero on the wrong side of that multiplication is
 * the 10× error this product exists to prevent. «۱ میلیون تومان» must reach the app as
 * 10_000_000 Rial, never as 1_000_000.
 */
data class BentoQuickAmount(
    val labelFa: String,
    val tomanAmount: Long,
) {
    /** The value the dashboard emits: Rial, the app's internal unit. */
    val rialAmount: Long get() = tomanAmount * 10L

    /** The same money in Rial with grouped digits, printed under the label as a self-check. */
    val rialCaption: String
        get() = "${PersianNumberUtil.toPersianGrouping(PersianNumberUtil.toPersianDigits(PersianNumberUtil.formatWithCommas(rialAmount)))} ریال"
}

/** PRD.md §4.2 «داشبورد بنتوگرید (Bento Grid) با مقادیر سریع متداول بانکی». */
val BentoQuickAmounts = listOf(
    BentoQuickAmount("۵۰ هزار تومان", 50_000L), // 500_000 Rial
    BentoQuickAmount("۱۰۰ هزار تومان", 100_000L), // 1_000_000 Rial
    BentoQuickAmount("۱ میلیون تومان", 1_000_000L), // 10_000_000 Rial
    BentoQuickAmount("۱۰ میلیون تومان", 10_000_000L), // 100_000_000 Rial
)

/** DESIGN_SYSTEM.md §2 — the widths the grid reflows through. */
private val BentoMediumWidth = 480.dp
private val BentoExpandedWidth = 720.dp

/**
 * PRD.md §4.2 — the Bento grid of common banking quick amounts.
 *
 * [onAmountSelected] always receives **Rial**, the unit the rest of the app works in, so the
 * mounting screen can hand it straight to the converter without a second conversion step.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BentoGridDashboard(
    onAmountSelected: (Long) -> Unit,
    modifier: Modifier = Modifier,
    amounts: List<BentoQuickAmount> = BentoQuickAmounts,
) {
    val palette = LocalThemeColors.current

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(
            modifier = modifier.fillMaxWidth(),
            // Space.Medium on the outer stack: the tiles themselves keep the 8dp Space.Small gap.
            verticalArrangement = Arrangement.spacedBy(Space.Medium),
        ) {
            Text(
                text = "داشبورد مقادیر سریع",
                fontSize = fs(16),
                fontWeight = FontWeight.Bold,
                color = palette.onSurface,
            )
            Text(
                text = "برچسب کاشی‌ها تومان است و مبلغ انتخاب‌شده ریال: یک میلیون تومان می‌شود ده میلیون ریال",
                fontSize = fs(11),
                color = palette.onSurfaceVariant,
                lineHeight = fs(17),
            )

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val columns = when {
                    maxWidth >= BentoExpandedWidth -> 4
                    maxWidth >= BentoMediumWidth -> 3
                    else -> 2
                }
                // An explicit tile width rather than fillMaxWidth(fraction): FlowRow resolves a
                // fraction against the space already left in the row, so every tile after the
                // first would come out smaller. One gap of slack absorbs the rounding.
                val tileWidth = (maxWidth - Space.Small * columns) / columns

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Space.Small),
                    verticalArrangement = Arrangement.spacedBy(Space.Small),
                ) {
                    amounts.forEach { tile ->
                        BentoQuickTile(
                            tile = tile,
                            width = tileWidth,
                            onPick = { onAmountSelected(tile.rialAmount) },
                        )
                    }
                }
            }
        }
    }
}

/** A tile sized to its own width token, never below the 48dp touch target of DESIGN_SYSTEM.md §6. */
@Composable
private fun BentoQuickTile(
    tile: BentoQuickAmount,
    width: Dp,
    onPick: () -> Unit,
) {
    val palette = LocalThemeColors.current

    GlassCard(
        modifier = Modifier
            .width(width)
            .heightIn(min = MinTouchTarget),
        shape = RoundedCornerShape(Radius.Medium),
        accentBorderColor = palette.primary.copy(alpha = 0.35f),
        subtle = true,
        onClick = onPick,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.Small, vertical = Space.Large),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Space.Micro),
        ) {
            Text(
                text = tile.labelFa,
                fontSize = fs(14),
                fontWeight = FontWeight.Bold,
                color = palette.primary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = tile.rialCaption,
                fontSize = fs(11),
                color = palette.onSurfaceVariant,
                textAlign = TextAlign.Center,
                lineHeight = fs(15),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
