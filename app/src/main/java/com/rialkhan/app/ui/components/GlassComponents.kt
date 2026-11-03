package com.rialkhan.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.rialkhan.app.data.model.ConversionResult
import com.rialkhan.app.ui.theme.LocalSurfaceStyle
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.theme.MinTouchTarget
import com.rialkhan.app.ui.theme.Radius
import com.rialkhan.app.ui.theme.Space
import com.rialkhan.app.ui.theme.ThemeColors
import com.rialkhan.app.ui.theme.ThemeSurfaceStyle
import com.rialkhan.app.ui.theme.fs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * DESIGN_SYSTEM.md §4.2 — the translucent floating layer used by the top bar,
 * bottom bar and financial island. Reads [LocalSurfaceStyle] so all chrome restyles
 * when the skin changes.
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(Radius.CardCompact),
    backgroundColor: Color? = null,
    borderColor: Color? = null,
    borderWidth: Dp = 1.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val palette = LocalThemeColors.current
    Box(
        modifier = modifier.skin(
            style = LocalSurfaceStyle.current,
            shape = shape,
            fill = backgroundColor ?: palette.glassBackground,
            stroke = borderColor ?: palette.glassBorder,
            borderWidth = borderWidth,
            elevation = 0.dp,
            palette = palette,
        ),
        content = content,
    )
}

/**
 * DESIGN_SYSTEM.md §4.1 — the adaptive card contract.
 *
 * Style behaviour belongs to the theme, not the call site: `BRUTAL` renders an unblurred
 * `Offset(5.dp, 5.dp)` slab behind a 2.dp ink stroke, `NEO_SOFT` renders an embossed pair of
 * coloured shadows, and the glass family renders a gradient light border over a tinted panel.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(Radius.Card),
    backgroundColor: Color? = null,
    borderColor: Color? = null,
    borderWidth: Dp = 1.dp,
    elevation: Dp = 6.dp,
    tintColor: Color? = null,
    accentBorderColor: Color? = null,
    subtle: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val palette = LocalThemeColors.current
    val baseFill = backgroundColor ?: palette.glassBackground
    val fill = when {
        tintColor != null -> lerp(baseFill, tintColor, if (subtle) 0.25f else 0.45f)
        subtle -> baseFill.dimmed(0.55f)
        else -> baseFill
    }
    val stroke = accentBorderColor ?: borderColor ?: palette.glassBorder

    val interactive = if (onClick != null) modifier.clickable(onClick = onClick) else modifier

    Box(
        modifier = interactive.skin(
            style = LocalSurfaceStyle.current,
            shape = shape,
            fill = fill,
            stroke = stroke,
            borderWidth = borderWidth,
            elevation = elevation,
            palette = palette,
        ),
        content = content,
    )
}

/**
 * Paints the per-style chrome. The brutalist slab uses [Modifier.drawBehind] rather than an
 * offset sibling `Box`: a `matchParentSize` child contributes nothing to measurement, so a
 * two-layer Box would collapse the card to zero height.
 */
@Composable
private fun Modifier.skin(
    style: ThemeSurfaceStyle,
    shape: Shape,
    fill: Color,
    stroke: Color,
    borderWidth: Dp,
    elevation: Dp,
    palette: ThemeColors,
): Modifier {
    val brutalistSlab = drawBehind {
        translate(BrutalistShadowOffset.toPx(), BrutalistShadowOffset.toPx()) {
            drawOutline(
                outline = shape.createOutline(size, layoutDirection, this),
                color = if (palette.isDark) Color(0xCC000000) else Color(0xFF0F172A),
            )
        }
    }

    val strokePx = if (style == ThemeSurfaceStyle.FLAT) borderWidth else borderWidth.coerceAtLeast(1.dp)

    return when (style) {
        ThemeSurfaceStyle.BRUTAL -> brutalistSlab
            .clip(shape)
            .background(fill)
            .border(BorderStroke(2.dp, stroke), shape)

        ThemeSurfaceStyle.FLAT -> this
            .clip(shape)
            .background(fill)
            .then(
                if (strokePx > 0.dp) Modifier.border(BorderStroke(1.dp, stroke), shape) else Modifier,
            )

        ThemeSurfaceStyle.NEO_SOFT -> this
            .shadow(
                elevation = elevation + 4.dp,
                shape = shape,
                clip = false,
                ambientColor = if (palette.isDark) Color.Black else Color(0xFFBCC7D6),
                spotColor = if (palette.isDark) Color.Black else Color.White,
            )
            .clip(shape)
            .background(fill)
            .border(BorderStroke(strokePx, stroke), shape)

        ThemeSurfaceStyle.NEON -> this
            .shadow(
                elevation = elevation.coerceAtLeast(4.dp),
                shape = shape,
                clip = false,
                ambientColor = palette.primary.copy(alpha = 0.4f),
                spotColor = palette.primary.copy(alpha = 0.7f),
            )
            .clip(shape)
            .background(fill)
            .border(BorderStroke(strokePx, stroke), shape)

        ThemeSurfaceStyle.AURORA -> this
            .shadow(elevation, shape, clip = false, spotColor = palette.shadowColor)
            .clip(shape)
            .background(fill)
            .border(
                BorderStroke(
                    strokePx,
                    Brush.linearGradient(listOf(stroke, palette.tertiary.copy(alpha = 0.5f), stroke)),
                ),
                shape,
            )

        ThemeSurfaceStyle.GLASS -> this
            .shadow(elevation, shape, clip = false, spotColor = palette.shadowColor)
            .clip(shape)
            .background(fill)
            .border(
                BorderStroke(
                    strokePx,
                    Brush.linearGradient(
                        listOf(
                            palette.glassHighlight,
                            stroke,
                            if (palette.isDark) Color.Transparent else palette.glassHighlight,
                        ),
                    ),
                ),
                shape,
            )
    }
}

private val BrutalistShadowOffset = 5.dp

/** Scales opacity multiplicatively; `Color.copy(alpha=)` replaces alpha instead of scaling it. */
private fun Color.dimmed(factor: Float): Color = Color(red, green, blue, alpha * factor)

@Composable
fun PersianAmountCard(
    result: ConversionResult,
    palette: ThemeColors,
    modifier: Modifier = Modifier,
    warning: String? = null,
    onSpeak: ((String) -> Unit)? = null,
    labelOverride: String? = null,
) {
    val clipboardManager = LocalClipboardManager.current
    var copiedToClipboard by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // DEFECT 3 — `formattedToman` and `formattedRial` are the engine's latin-digit machine strings
    // (`PersianNumberUtil.formatWithCommas` output). This card is the money figure the user reads, so
    // it prints Persian digits through the same path the bento tiles use, and the copied text with it.
    // T-27 — the Toman string also carries the sub-Toman residue (`0.5` for five Rial), so it goes
    // through [persianDecimalDigits]: Persian digits around the engine's ASCII full stop read as a
    // thousands mark, which is a separator error on the one figure this app may not get wrong.
    val tomanFa = persianDecimalDigits(result.formattedToman)
    val rialFa = persianDigits(result.formattedRial)

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        GlassCard(
            modifier = modifier.fillMaxWidth(),
            tintColor = palette.surfaceVariant,
            accentBorderColor = palette.primary.copy(alpha = 0.4f),
            borderWidth = 1.5.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Space.XL),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(Radius.Small))
                            .background(palette.primary.copy(alpha = 0.2f))
                            .padding(horizontal = Space.Medium, vertical = Space.Micro),
                    ) {
                        Text(
                            text = labelOverride ?: "معادل سازی قطعی",
                            color = palette.primary,
                            fontSize = fs(12),
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    if (onSpeak != null) {
                        IconButton(
                            modifier = Modifier.size(MinTouchTarget),
                            onClick = { onSpeak(result.tomanWords) },
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = "بلندخوانی مبلغ",
                                tint = palette.onSurfaceVariant,
                            )
                        }
                    }

                    IconButton(
                        modifier = Modifier.size(MinTouchTarget),
                        onClick = {
                            clipboardManager.setText(
                                AnnotatedString(
                                    "$tomanFa تومان\n$rialFa ریال\n" +
                                        "به حروف: ${result.tomanWords} تومان",
                                ),
                            )
                            copiedToClipboard = true
                            scope.launch {
                                delay(2000)
                                copiedToClipboard = false
                            }
                        },
                    ) {
                        Icon(
                            imageVector = if (copiedToClipboard) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            contentDescription = "کپی در کلیپ‌بورد",
                            tint = if (copiedToClipboard) palette.primary else palette.onSurfaceVariant,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(Space.X2L))

                // T-1, same class — this is the second place the Toman figure is printed, and it
                // carried the same silent-clip hazard: a grouped number has no break opportunity, so
                // at fs(32) a long amount ran past the card and the left (least-significant) end was
                // cut off with nothing on screen to say so. [AmountFigure] shrinks it to fit instead.
                AmountFigure(
                    text = tomanFa,
                    color = palette.primary,
                    maxFontSize = 32,
                    minFontSize = 14,
                )
                Text(
                    text = "تومان",
                    fontSize = fs(15),
                    fontWeight = FontWeight.SemiBold,
                    color = palette.primary.copy(alpha = 0.85f),
                )

                Spacer(modifier = Modifier.height(Space.Large))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Radius.Medium))
                        .background(palette.surface.copy(alpha = 0.8f))
                        .border(1.dp, palette.outline.copy(alpha = 0.3f), RoundedCornerShape(Radius.Medium))
                        .padding(horizontal = Space.Large, vertical = Space.Small),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "معادل رسمی ریال:",
                            fontSize = fs(13),
                            color = palette.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = "$rialFa ریال",
                            fontSize = fs(15),
                            fontWeight = FontWeight.Bold,
                            color = palette.onSurface,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(Space.XL))

                Text(
                    text = "مبلغ به حروف: ${result.tomanWords}",
                    fontSize = fs(14),
                    fontWeight = FontWeight.Medium,
                    color = palette.onSurface.copy(alpha = 0.9f),
                    textAlign = TextAlign.Center,
                    lineHeight = fs(22),
                )

                AnimatedVisibility(visible = warning != null) {
                    warning?.let { warnMsg ->
                        Column {
                            Spacer(modifier = Modifier.height(Space.Medium))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(Radius.Small))
                                    .background(palette.errorColor.copy(alpha = 0.15f))
                                    .border(
                                        1.dp,
                                        palette.errorColor.copy(alpha = 0.4f),
                                        RoundedCornerShape(Radius.Small),
                                    )
                                    .padding(Space.Small),
                            ) {
                                Text(
                                    text = warnMsg,
                                    color = palette.errorColor,
                                    fontSize = fs(12),
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun StatusBadge(
    title: String,
    isActive: Boolean,
    activeColor: Color,
    inactiveColor: Color = Color.Gray,
    modifier: Modifier = Modifier,
) {
    val tint = if (isActive) activeColor else inactiveColor
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.15f))
            .border(1.dp, tint.copy(alpha = 0.35f), CircleShape)
            .padding(horizontal = Space.Medium, vertical = Space.Micro),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(tint),
        )
        Spacer(modifier = Modifier.width(Space.Small))
        Text(
            text = title,
            fontSize = fs(11),
            fontWeight = FontWeight.Medium,
            color = tint,
        )
    }
}
