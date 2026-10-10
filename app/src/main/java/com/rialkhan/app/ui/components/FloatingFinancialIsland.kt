package com.rialkhan.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rialkhan.app.data.model.ConversionResult
import com.rialkhan.app.domain.engine.PersianNumberUtil
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.theme.MinTouchTarget
import com.rialkhan.app.ui.theme.Radius
import com.rialkhan.app.ui.theme.Space
import com.rialkhan.app.ui.theme.fs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * DESIGN_SYSTEM.md §4.3 — the Floating Financial Island.
 *
 * The amount counts up rather than snapping: the eye needs the motion to confirm that the
 * displayed Toman figure is derived from the typed Rial figure, which is the whole product
 * promise of the app.
 */
@Composable
fun FloatingFinancialIsland(
    result: ConversionResult?,
    modifier: Modifier = Modifier,
    onSpeak: ((String) -> Unit)? = null,
    onShare: ((String) -> Unit)? = null,
) {
    val palette = LocalThemeColors.current
    val clipboard = LocalClipboardManager.current
    // DEFECT 3 — the copied/shared reading is money the user reads on screen, so it carries Persian
    // digits like the figure above it. `formattedToman`/`formattedRial` are the engine's latin-digit
    // machine strings; PersianNumberUtil.parseAmount accepts both glyph sets, so pasting this back in
    // still reads. T-27: the Toman string also carries the engine's sub-Toman residue (`0.5`), so it
    // goes through [persianDecimalDigits] to get the Persian separator rather than a Latin full stop.
    val shareText = result?.let {
        "${persianDecimalDigits(it.formattedToman)} تومان\n" +
            "${persianDigits(it.formattedRial)} ریال\n" +
            "به حروف: ${it.tomanWords}"
    }.orEmpty()

    var copied by remember { mutableStateOf(false) }

    // T-28 — «کپی شد» used to be a one-way latch: nothing ever cleared it, so after the first copy
    // the button read as a confirmed copy forever, including after the amount changed and after a
    // second press that had nothing new to show. The confirmation now lasts a moment and expires.
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_600)
            copied = false
        }
    }

    AnimatedVisibility(visible = result != null) {
        val current = result ?: return@AnimatedVisibility
        GlassSurface(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = Space.Large, vertical = Space.X2L),
            shape = RoundedCornerShape(Radius.Card),
            backgroundColor = palette.glassBackground,
            borderColor = palette.primary.copy(alpha = 0.35f),
            borderWidth = 1.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Space.XL),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "تومان",
                    fontSize = fs(12),
                    fontWeight = FontWeight.SemiBold,
                    color = palette.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(Space.Micro))

                // T-25 — the figure used to count up from zero over 520ms. That means for half a second
                // this screen showed an amount the receipt never had, next to the words card below it
                // printing the real one: two different numbers, both looking finished, and the count-up
                // ran on a Float, which cannot hold every integer above ~1e7. A money screen whose job
                // is to prevent a dropped zero has no business inventing intermediate amounts, so the
                // tween is gone and the true target is printed the moment it is known.
                val counted = current.tomanAmount
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    // DEFECT 3 — this is the figure the screen exists to show, so it is printed with the
                    // same Persian grouped digits the bento tiles use, never the engine's latin ones.
                    //
                    // T-1 — it used to be a `maxLines = 1` Text with `TextOverflow.Clip`. A grouped
                    // number has no break opportunity, so "one line" plus "too wide" did not wrap: it
                    // clipped, and in RTL the clip takes the left edge — the least-significant digits.
                    // «۱,۲۵۰,۰۰۰,۰۰۰» could therefore come out as «۱,۲۵۰,۰۰۰» with nothing on screen to
                    // say so, which is a 1000x misread handed to the user in the one figure this app
                    // exists to get right. [AmountFigure] shrinks the font until the whole number fits
                    // on the line, so the figure is always complete; DESIGN_SYSTEM.md §6 forbids
                    // clipped text.
                    AmountFigure(
                        text = persianAmount(counted),
                        color = palette.primary,
                        maxFontSize = 40,
                        minFontSize = 16,
                    )
                }

                Spacer(modifier = Modifier.height(Space.Small))

                Text(
                    text = current.tomanWords,
                    fontSize = fs(13),
                    fontWeight = FontWeight.Medium,
                    color = palette.onSurface,
                    textAlign = TextAlign.Center,
                    lineHeight = fs(19),
                    modifier = Modifier.fillMaxWidth(),
                )

                if (current.remainderRial > 0L) {
                    Spacer(modifier = Modifier.height(Space.Small))
                    Text(
                        text = "باقی‌مانده: ${persianAmount(current.remainderRial)} ریال (نیم‌تومان‌ها)",
                        fontSize = fs(11),
                        color = palette.onSurfaceVariant,
                    )
                }

                Spacer(modifier = Modifier.height(Space.Medium))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IslandAction(
                        icon = Icons.Rounded.ContentCopy,
                        label = if (copied) "کپی شد" else "کپی",
                        tint = if (copied) palette.primary else palette.onSurfaceVariant,
                        onClick = {
                            clipboard.setText(AnnotatedString(shareText))
                            copied = true
                        },
                    )
                    Spacer(modifier = Modifier.width(Space.Medium))
                    if (onSpeak != null) {
                        IslandAction(
                            icon = Icons.AutoMirrored.Rounded.VolumeUp,
                            label = "پخش صوت",
                            tint = palette.onSurfaceVariant,
                            onClick = { onSpeak(current.tomanWords) },
                        )
                        Spacer(modifier = Modifier.width(Space.Medium))
                    }
                    if (onShare != null) {
                        IslandAction(
                            icon = Icons.Rounded.IosShare,
                            label = "اشتراک",
                            tint = palette.onSurfaceVariant,
                            onClick = { onShare(shareText) },
                        )
                    }
                }
            }
        }
    }
}

/** A labelled action that still honours the 48dp minimum touch target from DESIGN_SYSTEM.md §5. */
@Composable
private fun IslandAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(
            modifier = Modifier.size(MinTouchTarget),
            onClick = onClick,
        ) {
            Icon(imageVector = icon, contentDescription = label, tint = tint)
        }
        Text(text = label, fontSize = fs(10), color = tint)
    }
}

/**
 * TASKS.md §5.2 — the quick-add chips.
 *
 * T-7 — the chip used to carry a hand-written `labelFa` next to a hand-written `rialDelta`, and the
 * label had no unit on it. [MainViewModel.applyQuickAmount] always adds **Rial**, so with the input
 * toggle on «تومان» the chip labelled «+۱۰۰ هزار» moved the field by ۱۰,۰۰۰: the label described a
 * different amount than the one the key applied, in a product whose whole purpose is that a number
 * on this screen means exactly one thing. The label is therefore *derived* from the delta now
 * ([quickAmountLabelFa]) and names its unit, so the two cannot drift apart, and the money the chip
 * adds stays the same money whatever the toggle says.
 */
data class QuickAmount(val rialDelta: Long) {
    /** The text on the chip: the unit is printed because the delta is always Rial. */
    val labelFa: String get() = quickAmountLabelFa(rialDelta)

    /**
     * How far the input field actually moves when this chip is pressed while the toggle is on
     * [isInputRial]. Rial is the authority — [MainViewModel.applyQuickAmount] adds [rialDelta] in
     * Rial and re-renders the field in its own unit — so on the Toman setting the digits step by a
     * tenth, which is the *same money* the label names. This is the function a test can hold
     * against the label; the two are now the same fact about one number.
     */
    fun fieldDelta(isInputRial: Boolean): Long =
        if (isInputRial) rialDelta else rialDelta / 10L
}

/** The unit the quick-add chips move the amount by, spelled out on every label. */
const val QuickAmountUnitFa: String = "ریال"

/** The other unit the same chips name, on the second line. */
const val QuickAmountTomanUnitFa: String = "تومان"

/**
 * The chip label for [rialDelta], built from the number itself: the tier is named with the engine's
 * own word from [PersianNumberUtil.scaleWordFor], so «۱۰۰ هزار» and 100_000 are the same fact stated
 * once rather than two strings that have to agree.
 *
 * Only whole tiers are named. Stripping every trailing zero would call 100_000 «۱ صد هزار» and
 * 1_000_000 «۱۰۰۰ هزار»; taking the largest multiple of three leaves the mantissa at one to three
 * digits, which is how the tier is actually read out loud («۱۰۰ هزار», «۱ میلیون»).
 *
 * A delta with fewer than three trailing zeros has no tier to stand on, so it is printed in full
 * with its thousands separators («+۲۵۰ ریال»).
 */
private fun quickAmountLabelIn(rialDelta: Long, unit: String): String {
    if (rialDelta <= 0L) return "+${persianAmount(0L)} $unit"
    var rest = rialDelta
    var trailingZeros = 0
    while (rest % 10L == 0L) {
        rest /= 10L
        trailingZeros++
    }
    val zeroCount = trailingZeros - trailingZeros % 3
    if (zeroCount == 0) return "+${persianAmount(rialDelta)} $unit"
    var divisor = 1L
    repeat(zeroCount) { divisor *= 10L }
    val mantissa = rialDelta / divisor
    return "+${persianAmount(mantissa)} ${PersianNumberUtil.scaleWordFor(zeroCount)} $unit"
}

fun quickAmountLabelFa(rialDelta: Long): String = quickAmountLabelIn(rialDelta, QuickAmountUnitFa)

/**
 * B-50: the same money in the other unit, on the chip's second line.
 *
 * A chip that named only Rial left the reader to divide, and a reader who guesses wrong adds the wrong
 * amount. This figure is exactly [QuickAmount.fieldDelta] on the Toman setting times ten, so the
 * residue a delta like 105 Rial leaves behind is dropped by the press too and the two cannot disagree.
 */
fun quickAmountTomanLabelFa(rialDelta: Long): String =
    quickAmountLabelIn(rialDelta / 10L, QuickAmountTomanUnitFa)

val DefaultQuickAmounts = listOf(
    QuickAmount(100_000L),
    QuickAmount(1_000_000L),
    QuickAmount(10_000_000L),
    QuickAmount(100_000_000L),
    QuickAmount(1_000_000_000L),
)

/**
 * Quick-add chips required by TASKS.md §5.2. Amounts are Rial, matching the input default; see
 * [QuickAmount] for why the label carries that unit.
 *
 * [FlowRow], not a `Row`: five chips do not fit a 412.dp phone, and a `Row` did not wrap the
 * overflow — it squeezed the fifth chip to a few pixels wide and let its label stack one glyph per
 * line, which measured 680 px of empty column under the chips on the SM-A155F (the gap between the
 * chip row's bottom at y=888 and the «کلیدهای صفر» header at y=1568 in
 * `docs/reports/raw/manual-04.xml`). That dead column sat directly above the zero-key row and is a
 * large part of why the keypad had to be hunted for after every tap (T-26). The zero-shortcut row
 * beside it already wraps this way.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickAmountRow(
    amounts: List<QuickAmount>,
    onPick: (QuickAmount) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalThemeColors.current
    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget),
        horizontalArrangement = Arrangement.spacedBy(Space.Small),
        verticalArrangement = Arrangement.spacedBy(Space.Small),
    ) {
        amounts.forEach { quick ->
            GlassCard(
                shape = RoundedCornerShape(Radius.Medium),
                subtle = true,
                onClick = { onPick(quick) },
                modifier = Modifier.heightIn(min = MinTouchTarget),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = Space.Medium, vertical = Space.Small),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = quick.labelFa,
                        fontSize = fs(12),
                        fontWeight = FontWeight.Bold,
                        color = palette.primary,
                    )

                    // B-50: the chip names the same money twice, Rial on top and the Toman it
                    // equals underneath, so nobody has to divide to know what a press will add.
                    Text(
                        text = quickAmountTomanLabelFa(quick.rialDelta),
                        fontSize = fs(11),
                        color = palette.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
