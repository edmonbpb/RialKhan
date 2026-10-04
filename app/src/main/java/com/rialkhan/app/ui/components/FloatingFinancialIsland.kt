package com.rialkhan.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.VolumeUp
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rialkhan.app.data.model.ConversionResult
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.theme.MinTouchTarget
import com.rialkhan.app.ui.theme.Radius
import com.rialkhan.app.ui.theme.Space
import com.rialkhan.app.ui.theme.fs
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
    // still reads.
    val shareText = result?.let {
        "${persianDigits(it.formattedToman)} تومان\n${persianDigits(it.formattedRial)} ریال\nبه حروف: ${it.tomanWords}"
    }.orEmpty()

    val counter = remember { Animatable(0f) }
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(result?.tomanAmount) {
        val target = (result?.tomanAmount ?: 0L).toFloat()
        // Above ~1e7 a Float cannot represent every integer, so the label is formatted from the
        // animated fraction against the true endpoint instead of from the animated value itself.
        counter.animateTo(
            targetValue = target,
            animationSpec = tween(durationMillis = 520),
        )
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

                val progress = if (counter.targetValue == 0f) 1f else (counter.value / counter.targetValue)
                val counted = (current.tomanAmount * progress.coerceIn(0f, 1f)).toLong()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    // DEFECT 3 — this is the figure the screen exists to show, so it is printed with the
                    // same Persian grouped digits the bento tiles use, never the engine's latin ones.
                    Text(
                        text = persianAmount(counted),
                        fontSize = fs(40),
                        fontWeight = FontWeight.Black,
                        color = palette.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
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
                            icon = Icons.Rounded.VolumeUp,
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

/** Quick-add chips required by TASKS.md §5.2. Amounts are Rial, matching the input default. */
data class QuickAmount(val labelFa: String, val rialDelta: Long)

val DefaultQuickAmounts = listOf(
    QuickAmount("+۱۰۰ هزار", 100_000L),
    QuickAmount("+۱ میلیون", 1_000_000L),
    QuickAmount("+۱۰ میلیون", 10_000_000L),
    QuickAmount("+۱۰۰ میلیون", 100_000_000L),
    QuickAmount("+۱ میلیارد", 1_000_000_000L),
)

@Composable
fun QuickAmountRow(
    amounts: List<QuickAmount>,
    onPick: (QuickAmount) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalThemeColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget),
        horizontalArrangement = Arrangement.spacedBy(Space.Small),
    ) {
        amounts.forEach { quick ->
            GlassCard(
                shape = RoundedCornerShape(Radius.Medium),
                subtle = true,
                onClick = { onPick(quick) },
                modifier = Modifier.heightIn(min = MinTouchTarget),
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = Space.Medium, vertical = Space.Small),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = quick.labelFa,
                        fontSize = fs(12),
                        fontWeight = FontWeight.Bold,
                        color = palette.primary,
                    )
                }
            }
        }
    }
}
