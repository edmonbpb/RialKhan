package com.rialkhan.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.rialkhan.app.domain.engine.PersianNumberUtil
import com.rialkhan.app.domain.money.InvoiceMath
import com.rialkhan.app.domain.money.InvoiceTotals
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.theme.MinTouchTarget
import com.rialkhan.app.ui.theme.Radius
import com.rialkhan.app.ui.theme.Space
import com.rialkhan.app.ui.theme.fs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The expense split an accountant needs on a shareable pre-invoice (PRD.md §4.2, persona 3).
 * Labels only: no amount lives here, so the card keeps Rial as its single stored unit.
 */
val InvoiceExpenseCategories = listOf(
    "سوپرمارکت",
    "رستوران و کافه",
    "پوشاک",
    "پزشکی و دارو",
    "قبض و خدمات",
    "سایر",
)

/**
 * DESIGN_SYSTEM.md §5.3 and PRD.md §4.2 — the Advanced Invoice Card.
 *
 * [baseRial] is Rial, the app's internal unit: the card derives every Toman figure it prints from
 * that Rial number instead of holding a second one, so a hand-copied zero cannot enter here.
 *
 * The arithmetic lives in [InvoiceMath] (pure Kotlin, unit tested); this composable only validates
 * the percentage field and renders the result. No height is fixed on any text, so the layout grows
 * instead of clipping when [com.rialkhan.app.ui.theme.AppFontSize.EXTRA_LARGE] (130 %) is active.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdvancedInvoiceCard(
    baseRial: Long,
    modifier: Modifier = Modifier,
    expenseCategories: List<String> = InvoiceExpenseCategories,
    onShare: ((String) -> Unit)? = null,
    onSave: ((InvoiceTotals) -> Unit)? = null,
) {
    val palette = LocalThemeColors.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var discountText by remember { mutableStateOf("") }
    // T-10 — VAT used to default to *on*, so the «مبلغ قابل پرداخت» line read ten per cent above
    // the amount the user had just typed, without anyone asking for tax. A pre-invoice that is
    // silently ten per cent high is the same class of error this app exists to prevent, so the
    // switch starts off and the customer decides.
    var vatEnabled by remember { mutableStateOf(false) }
    var category by remember(expenseCategories) {
        mutableStateOf(expenseCategories.firstOrNull().orEmpty())
    }
    var copied by remember { mutableStateOf(false) }

    // A blank field means "no discount", not a broken one. An out-of-range percentage is shown as an
    // error and the totals are withheld: InvoiceMath rejects it rather than clamping it, so the card
    // never prints a figure that quietly disagrees with what the user typed.
    // The digits are normalised first because a Persian keyboard types ۱۲ and not 12; parsing those
    // glyphs as Latin numbers would fail and the discount would silently read back as zero.
    val percent = PersianNumberUtil.toEnglishDigits(discountText).toIntOrNull() ?: 0
    val percentInRange = percent in InvoiceMath.MinPercent..InvoiceMath.MaxPercent
    // T-8 — the ceiling belongs in this guard as much as the sign does, and the whole guard now
    // lives in [invoiceTotalsOrNull] where a plain JVM test can reach it: see the reason there.
    val totals: InvoiceTotals? = invoiceTotalsOrNull(
        baseRial = baseRial,
        discountPercent = percent,
        applyVat = vatEnabled,
    )
    val invoiceText = totals?.let { buildInvoiceSummary(it, category) }.orEmpty()

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        GlassCard(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(Radius.Card),
            tintColor = palette.surfaceVariant,
            accentBorderColor = palette.primary.copy(alpha = 0.4f),
            borderWidth = 1.5.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Space.Large),
                verticalArrangement = Arrangement.spacedBy(Space.Medium),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(palette.primary.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Calculate,
                            contentDescription = null,
                            tint = palette.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(Space.Medium))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "کارت پیش‌فاکتور پیشرفته",
                            fontSize = fs(16),
                            fontWeight = FontWeight.Bold,
                            color = palette.onSurface,
                        )
                        Text(
                            text = "تخفیف درصدی، ارزش افزوده ۱۰٪، دسته‌بندی هزینه و متن قابل اشتراک",
                            fontSize = fs(12),
                            color = palette.onSurfaceVariant,
                            lineHeight = fs(18),
                        )
                    }
                }

                if (baseRial < 0L) {
                    NoticeBanner(
                        text = "مبلغ پایهٔ فاکتور نمی‌تواند منفی باشد",
                        tone = NoticeTone.Blocked,
                    )
                } else if (baseRial > InvoiceMath.MaxSupportedBaseRial) {
                    // T-8 — the same notice component, with the engine's own wording for a figure it
                    // cannot express (PersianNumberUtil.UNSUPPORTED_SCALE_MARKER). The totals are
                    // withheld rather than estimated: a payable amount past the ceiling is a number
                    // the app would have to invent.
                    NoticeBanner(
                        text = "مبلغ پایهٔ فاکتور خارج از محدوده است",
                        tone = NoticeTone.Blocked,
                    )
                }

                OutlinedTextField(
                    value = discountText,
                    onValueChange = { raw -> discountText = raw.filter(Char::isDigit).take(3) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MinTouchTarget),
                    label = { Text("درصد تخفیف") },
                    placeholder = { Text("مثلاً ۱۰") },
                    trailingIcon = {
                        Text(
                            text = "٪",
                            fontSize = fs(16),
                            color = palette.onSurfaceVariant,
                            modifier = Modifier.padding(end = Space.Large),
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(Radius.Medium),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = palette.onSurface,
                        unfocusedTextColor = palette.onSurface,
                        focusedBorderColor = palette.primary.copy(alpha = 0.6f),
                        unfocusedBorderColor = palette.outline.copy(alpha = 0.35f),
                        focusedContainerColor = palette.glassBackground,
                        unfocusedContainerColor = palette.glassBackground,
                        cursorColor = palette.primary,
                    ),
                )

                if (!percentInRange) {
                    NoticeBanner(
                        text = "درصد تخفیف باید عددی بین ۰ تا ۱۰۰ باشد",
                        tone = NoticeTone.Blocked,
                    )
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Space.Small),
                    verticalArrangement = Arrangement.spacedBy(Space.Small),
                ) {
                    DiscountPercentPresets.forEach { preset ->
                        SelectChip(
                            label = if (preset == 0) "بدون تخفیف" else percentSuffix(preset),
                            selected = percent == preset,
                            onClick = { discountText = preset.toString() },
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Radius.Medium))
                        .heightIn(min = MinTouchTarget)
                        .clickable { vatEnabled = !vatEnabled }
                        .padding(horizontal = Space.Small, vertical = Space.Medium),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "مالیات بر ارزش افزوده (${percentSuffix(InvoiceMath.DefaultVatRatePercent)})",
                            fontSize = fs(14),
                            fontWeight = FontWeight.SemiBold,
                            color = palette.onSurface,
                        )
                        Text(
                            text = "به مبلغ پس از کسر تخفیف افزوده می‌شود",
                            fontSize = fs(11),
                            color = palette.onSurfaceVariant,
                            lineHeight = fs(16),
                        )
                    }
                    Switch(checked = vatEnabled, onCheckedChange = { vatEnabled = it })
                }

                Text(
                    text = "دسته‌بندی هزینه",
                    fontSize = fs(13),
                    fontWeight = FontWeight.Bold,
                    color = palette.primary,
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Space.Small),
                    verticalArrangement = Arrangement.spacedBy(Space.Small),
                ) {
                    expenseCategories.forEach { candidate ->
                        SelectChip(
                            label = candidate,
                            selected = category == candidate,
                            onClick = { category = candidate },
                        )
                    }
                }

                if (totals != null) {
                    GlassSurface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(Radius.Medium),
                        backgroundColor = palette.surface.copy(alpha = 0.45f),
                        borderColor = palette.outline.copy(alpha = 0.25f),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(Space.Medium),
                            verticalArrangement = Arrangement.spacedBy(Space.Small),
                        ) {
                            InvoiceLine(
                                label = "مبلغ پایه",
                                value = rialText(totals.baseRial),
                                secondary = tomanText(totals.baseRial),
                            )
                            if (totals.discountRial > 0L) {
                                InvoiceLine(
                                    label = "تخفیف ${percentSuffix(totals.discountPercent)}",
                                    value = "منهای ${rialText(totals.discountRial)}",
                                    secondary = tomanText(totals.discountRial),
                                    tint = palette.errorColor,
                                )
                            }
                            if (totals.vatApplied && totals.vatRial > 0L) {
                                InvoiceLine(
                                    label = "مالیات ارزش افزوده ${percentSuffix(totals.vatRatePercent)}",
                                    value = "به‌همراه ${rialText(totals.vatRial)}",
                                    secondary = tomanText(totals.vatRial),
                                    tint = palette.secondary,
                                )
                            }

                            Spacer(modifier = Modifier.height(Space.Micro))

                            Text(
                                text = "مبلغ قابل پرداخت",
                                fontSize = fs(13),
                                fontWeight = FontWeight.Bold,
                                color = palette.onSurface,
                            )
                            Text(
                                text = rialText(totals.finalRial),
                                fontSize = fs(26),
                                fontWeight = FontWeight.Black,
                                color = palette.primary,
                                textAlign = TextAlign.Start,
                                lineHeight = fs(34),
                            )
                            Text(
                                text = tomanText(totals.finalRial),
                                fontSize = fs(14),
                                fontWeight = FontWeight.SemiBold,
                                color = palette.primary.copy(alpha = 0.85f),
                            )
                            Text(
                                text = "به حروف: ${PersianNumberUtil.convertRialToToman(totals.finalRial).tomanWords}",
                                fontSize = fs(12),
                                color = palette.onSurface.copy(alpha = 0.85f),
                                textAlign = TextAlign.Start,
                                lineHeight = fs(19),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "متن فاکتور",
                            fontSize = fs(13),
                            fontWeight = FontWeight.Bold,
                            color = palette.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            modifier = Modifier.size(MinTouchTarget),
                            onClick = {
                                clipboard.setText(AnnotatedString(invoiceText))
                                copied = true
                                scope.launch {
                                    delay(2000)
                                    copied = false
                                }
                            },
                        ) {
                            Icon(
                                imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                contentDescription = if (copied) "کپی شد" else "کپی متن فاکتور در کلیپ‌بورد",
                                tint = if (copied) palette.primary else palette.onSurfaceVariant,
                            )
                        }
                    }

                    GlassSurface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(Radius.Small),
                        backgroundColor = palette.surface.copy(alpha = 0.3f),
                        borderColor = palette.outline.copy(alpha = 0.2f),
                    ) {
                        Text(
                            text = invoiceText,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(Space.Medium),
                            fontSize = fs(12),
                            color = palette.onSurface.copy(alpha = 0.9f),
                            lineHeight = fs(19),
                        )
                    }

                    if (onShare != null) {
                        Button(
                            onClick = { onShare(invoiceText) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = MinTouchTarget),
                            shape = RoundedCornerShape(Radius.Medium),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.primary,
                                contentColor = palette.onPrimary,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.IosShare,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(Space.Small))
                            Text(
                                text = "اشتراک‌گذاری فاکتور",
                                fontSize = fs(15),
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    // T-16 — the card hands over the very `InvoiceTotals` it printed, so the row the
                    // caller stores cannot be a figure this screen never showed. It lives inside the
                    // totals block for the same reason the totals do: past
                    // `InvoiceMath.MaxSupportedBaseRial` there are no totals, so there is nothing to
                    // save and no button to ask for it.
                    if (onSave != null) {
                        Button(
                            onClick = { onSave(totals) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = MinTouchTarget),
                            shape = RoundedCornerShape(Radius.Medium),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.secondary,
                                contentColor = palette.onSecondary,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Save,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(Space.Small))
                            Text(
                                text = "ذخیره در تاریخچه",
                                fontSize = fs(15),
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * T-8 — the invoice card's entire validity guard, as a pure function: the totals, or `null` when an
 * input is outside what [InvoiceMath] accepts.
 *
 * The card used to write `if (percentInRange && baseRial >= 0L) InvoiceMath.calculate(...)` and
 * [InvoiceMath.calculate] also `require`s `baseRial <= MaxSupportedBaseRial` (10^18 Rial) — it
 * throws rather than clamp. Two presses of a zero-shortcut key carry the typed field past that
 * ceiling, so the `IllegalArgumentException` landed inside composition and took the app down.
 *
 * Rejecting here instead means the card never asks the engine for a figure it would refuse: the
 * totals block is withheld and the notice above it says so. Nothing is estimated, because a payable
 * amount beyond the ceiling is a number the app would have to invent.
 */
internal fun invoiceTotalsOrNull(
    baseRial: Long,
    discountPercent: Int,
    applyVat: Boolean,
    vatRatePercent: Int = InvoiceMath.DefaultVatRatePercent,
): InvoiceTotals? {
    if (baseRial < 0L || baseRial > InvoiceMath.MaxSupportedBaseRial) return null
    if (discountPercent !in InvoiceMath.MinPercent..InvoiceMath.MaxPercent) return null
    if (vatRatePercent !in InvoiceMath.MinPercent..InvoiceMath.MaxPercent) return null
    return InvoiceMath.calculate(
        baseRial = baseRial,
        discountPercent = discountPercent,
        applyVat = applyVat,
        vatRatePercent = vatRatePercent,
    )
}

/** The discount shortcuts of the invoice card, kept next to the field they write into. */
private val DiscountPercentPresets = listOf(0, 5, 10, 15, 20)

/**
 * One label/value pair of the live totals. Both texts wrap rather than fade, so a 130 % font scale
 * pushes the row taller instead of cutting a digit off a payable amount.
 */
@Composable
private fun InvoiceLine(
    label: String,
    value: String,
    secondary: String,
    modifier: Modifier = Modifier,
    tint: Color = LocalThemeColors.current.onSurface,
) {
    val palette = LocalThemeColors.current
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                fontSize = fs(12),
                color = palette.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(Space.Small))
            Text(
                text = value,
                fontSize = fs(13),
                fontWeight = FontWeight.Bold,
                color = tint,
                textAlign = TextAlign.End,
            )
        }
        Text(
            text = secondary,
            fontSize = fs(11),
            color = palette.onSurfaceVariant.copy(alpha = 0.8f),
            textAlign = TextAlign.End,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Rial is the authoritative figure, so the grouped digits are always the Rial ones.
 *
 * B-19 — internal rather than private so a JVM test can pin this caption against [persianAmount] for
 * the same figure: the invoice line has to *be* the funnel's own string, not a copy of the rule that
 * happens to match today.
 */
internal fun rialText(rial: Long): String = "${persianAmount(rial)} ریال"

/**
 * The Toman line of a Rial amount. `convertRialToToman` keeps an odd Rial as a half-Toman decimal
 * instead of dropping it, so a half-Toman invoice never shows as a whole one.
 *
 * T-27 — the decimal goes through [persianDecimalDigits]: the engine's machine string is `0.5` with
 * an ASCII full stop, and Persian digits around a Latin separator read as a thousands mark.
 */
private fun tomanText(rial: Long): String =
    "${persianDecimalDigits(PersianNumberUtil.convertRialToToman(rial).formattedToman)} تومان"

private fun percentSuffix(percent: Int): String =
    "${PersianNumberUtil.toPersianDigits(percent.toString())}٪"

/** The «متن فاکتور» payload: words plus grouped digits, ready for a messenger paste. */
private fun buildInvoiceSummary(totals: InvoiceTotals, category: String): String =
    buildString {
        appendLine("پیش‌فاکتور ریال‌خوان")
        appendLine("دسته‌بندی: $category")
        appendLine("--------------------------------")
        appendLine("مبلغ پایه: ${rialText(totals.baseRial)} — ${tomanText(totals.baseRial)}")
        if (totals.discountRial > 0L) {
            appendLine(
                "تخفیف ${percentSuffix(totals.discountPercent)}: " +
                    "${rialText(totals.discountRial)} — ${tomanText(totals.discountRial)}",
            )
        }
        if (totals.vatApplied && totals.vatRial > 0L) {
            appendLine(
                "مالیات بر ارزش افزوده ${percentSuffix(totals.vatRatePercent)}: " +
                    "${rialText(totals.vatRial)} — ${tomanText(totals.vatRial)}",
            )
        }
        appendLine("--------------------------------")
        appendLine(
            "مبلغ قابل پرداخت: ${rialText(totals.finalRial)} — ${tomanText(totals.finalRial)}",
        )
        appendLine(
            "به حروف: ${PersianNumberUtil.convertRialToToman(totals.finalRial).tomanWords}",
        )
        append("ثبت‌شده با ریال‌خوان")
    }
