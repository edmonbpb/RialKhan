package com.rialkhan.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rialkhan.app.domain.engine.PersianNumberUtil
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.theme.MinTouchTarget
import com.rialkhan.app.ui.theme.Radius
import com.rialkhan.app.ui.theme.Space
import com.rialkhan.app.ui.theme.fs
import kotlin.math.roundToInt

/** The severity of a [NoticeBanner]; drives its colour and icon together. */
enum class NoticeTone { Ok, Blocked, Warn, Idle }

/**
 * A titled glass panel used by every settings-style screen, so spacing and header treatment
 * stay identical between the appearance, network, AI and backup sections.
 */
@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalThemeColors.current
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.Large),
        backgroundColor = palette.surface.copy(alpha = 0.55f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Space.Large),
            verticalArrangement = Arrangement.spacedBy(Space.Medium),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        fontSize = fs(15),
                        fontWeight = FontWeight.Bold,
                        color = palette.primary,
                    )
                    if (subtitle != null) {
                        Text(
                            text = subtitle,
                            fontSize = fs(11),
                            color = palette.onSurfaceVariant,
                            lineHeight = fs(15),
                        )
                    }
                }
                action?.invoke()
            }
            content()
        }
    }
}

/** Full-width status strip. Used for the sanction red, success green and proxy warnings. */
@Composable
fun NoticeBanner(
    text: String,
    tone: NoticeTone,
    modifier: Modifier = Modifier,
) {
    val palette = LocalThemeColors.current
    val color: Color = when (tone) {
        NoticeTone.Ok -> palette.successColor
        NoticeTone.Blocked -> palette.errorColor
        NoticeTone.Warn -> palette.warningColor
        NoticeTone.Idle -> palette.onSurfaceVariant
    }
    val icon: ImageVector = when (tone) {
        NoticeTone.Ok -> Icons.Rounded.CheckCircle
        NoticeTone.Blocked -> Icons.Rounded.Warning
        NoticeTone.Warn -> Icons.Rounded.Warning
        NoticeTone.Idle -> Icons.Rounded.Info
    }
    GlassSurface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.Medium),
        backgroundColor = color.copy(alpha = 0.12f),
        borderColor = color.copy(alpha = 0.4f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Space.Medium),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(Space.Small))
            Text(
                text = text,
                fontSize = fs(12),
                color = color,
                fontWeight = FontWeight.Medium,
                lineHeight = fs(17),
                textAlign = TextAlign.Start,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** A compact single-choice filter pill with the documented minimum touch height. */
@Composable
fun SelectChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalThemeColors.current
    GlassCard(
        modifier = modifier.heightIn(min = MinTouchTarget),
        shape = RoundedCornerShape(Radius.Small),
        accentBorderColor = if (selected) palette.primary else palette.outline,
        subtle = !selected,
        onClick = onClick,
    ) {
        Box(
            modifier = Modifier.padding(horizontal = Space.Medium, vertical = Space.Small),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                fontSize = fs(12),
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = if (selected) palette.primary else palette.onSurfaceVariant,
            )
        }
    }
}

/** The radio marker used by the DNS and theme lists. */
@Composable
fun RadioDot(
    selected: Boolean,
    modifier: Modifier = Modifier,
    color: Color = LocalThemeColors.current.primary,
) {
    Box(
        modifier = modifier
            .size(20.dp)
            .clip(CircleShape)
            .border(2.dp, color.copy(alpha = if (selected) 1f else 0.45f), CircleShape)
            .padding(3.dp)
            .background(if (selected) color else Color.Transparent, CircleShape),
    )
}

/**
 * DEFECT 3 (TEST_PLAN.md section 1, PRD.md section 4.2) — the single path for money digits on screen.
 *
 * [PersianNumberUtil.formatWithCommas] groups correctly but still returns ASCII `0-9`, and
 * `ConversionResult.formattedToman` / `formattedRial` are built from it, so the result card printed
 * latin digits while the bento tiles beside it printed Persian ones. In a Persian financial app the
 * money figure is the one number that must not be ambiguous, so every grouped amount the user reads
 * goes through here. B-19 moved the rule itself to [PersianNumberUtil.toPersianAmount], engine side,
 * so the ViewModel reaches the same rule without importing a view; this is the display name for it.
 */
fun persianAmount(value: Long): String = PersianNumberUtil.toPersianAmount(value)

/**
 * Persian digits, and the Persian grouping mark, for text the engine has already grouped and
 * punctuated — B-16. One funnel on purpose: the island headline, the result card, the invoice line
 * and the exported file all read a number the same way or they disagree in front of the user.
 *
 * The body is engine-side ([PersianNumberUtil.toPersianDisplay]) so `data/` and the ViewModel read a
 * number the same way without importing this file; this stays the view's own name for it.
 */
fun persianDigits(value: String): String = PersianNumberUtil.toPersianDisplay(value)

/**
 * T-27 — Persian digits with the *Persian* decimal separator.
 *
 * `ConversionResult.formattedToman` is built as `0.5` with an ASCII full stop (`PersianNumberUtil.kt:345`),
 * and [persianDigits] only maps the digits, so a sub-Toman residue
 * reached the screen as «۰.۹ تومان»: Persian digits around a Latin separator, which an Iranian eye
 * reads as a thousands mark. U+066B (`٫`, ARABIC DECIMAL SEPARATOR) is the Persian decimal point,
 * and it pairs with the U+066A «٪» the invoice card already prints.
 */
fun persianDecimalDigits(value: String): String =
    persianDigits(value).replace('.', '\u066B')

/**
 * Wider than Vazirmatn's real advance for a digit (~0.5em) or a comma (~0.3em), in em per
 * character. Deliberately pessimistic: an over-generous budget can only ever pick a *smaller*
 * font, never one that overflows the box.
 */
private const val GlyphWidthEm = 0.68f

/**
 * T-1 / T-9 — a money figure that is never cut off.
 *
 * A grouped amount contains no break opportunity («۱,۲۵۰,۰۰۰» is a single unbreakable token for
 * the line breaker), so a `maxLines = 1` [Text] does not wrap when it gets too wide: it clips.
 * In RTL the clip eats the *left* edge, which is the least-significant digits — a silently
 * shortened amount, the exact failure this app exists to prevent, and DESIGN_SYSTEM.md §6 forbids
 * fixed-height clipped text.
 *
 * The figure is therefore shrunk to the width it actually got, which keeps the whole number on
 * one line and unbroken. `TextOverflow.Ellipsis` stays as the backstop: were a future font wider
 * than the budget, the user would see «…» rather than a digit that vanished without a trace.
 */
@Composable
fun AmountFigure(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    maxFontSize: Int = 40,
    minFontSize: Int = 16,
    fontWeight: FontWeight = FontWeight.Black,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val availableSp = with(LocalDensity.current) { maxWidth.toSp().value }
        val fitSp = availableSp / (text.length.coerceAtLeast(1) * GlyphWidthEm)
        Text(
            text = text,
            fontSize = fs(fitSp.roundToInt().coerceIn(minFontSize, maxFontSize)),
            fontWeight = fontWeight,
            color = color,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
