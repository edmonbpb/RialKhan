package com.rialkhan.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backspace
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rialkhan.app.domain.engine.PersianNumberUtil
import com.rialkhan.app.ui.components.GlassSurface
import com.rialkhan.app.ui.components.PersianAmountCard
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.viewmodel.MainViewModel
import kotlinx.coroutines.launch
import com.rialkhan.app.ui.theme.fs
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import com.rialkhan.app.ui.components.DefaultQuickAmounts
import com.rialkhan.app.ui.components.FloatingFinancialIsland
import com.rialkhan.app.ui.components.QuickAmountRow

private const val MAX_DIGITS = 15

/**
 * صفحه «تبدیل دستی» (Manual Input Screen).
 *
 * چیدمان کاملاً راست‌چین (RTL) شامل:
 * ۱. فیلد ورودی بزرگ با نمایش ارقام فارسی و جداکننده هزارگان.
 * ۲. کیپد عددی ۰ تا ۹ به همراه کلید «۰۰»، «حذف رقم» (Backspace) و «پاک کردن کامل».
 * ۳. کلید تعویض واحد ورودی بین «ریال» و «تومان».
 * ۴. نمایش نتیجه تبدیل از طریق [PersianAmountCard].
 * ۵. دکمه «ذخیره در تاریخچه» برای ثبت دائمی نتیجه در پایگاه داده محلی.
 */
@Composable
fun ManualInputScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val palette = LocalThemeColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }

    val inputText by viewModel.manualInputText.collectAsStateWithLifecycle()
    val isInputRial by viewModel.isInputRial.collectAsStateWithLifecycle()
    val conversionResult by viewModel.manualConversionResult.collectAsStateWithLifecycle()

    val unitLabel = if (isInputRial) "ریال" else "تومان"

    fun appendDigit(digit: String) {
        if (inputText.length >= MAX_DIGITS) return
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        viewModel.onManualInputChanged(inputText + digit)
    }

    fun removeLastDigit() {
        if (inputText.isEmpty()) return
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        viewModel.onManualInputChanged(inputText.dropLast(1))
    }

    fun clearAll() {
        if (inputText.isEmpty()) return
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        viewModel.onManualInputChanged("")
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(palette.backgroundGradient)
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "تبدیل دستی",
                fontSize = fs(22),
                fontWeight = FontWeight.Bold,
                color = palette.onBackground
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "مبلغ را با کیپد یا صفحه‌کلید وارد کنید",
                fontSize = fs(13),
                color = palette.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(20.dp))

            GlassSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                backgroundColor = palette.glassBackground,
                borderColor = palette.glassBorder,
                borderWidth = 1.5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (inputText.isEmpty()) "۰" else PersianNumberUtil.toPersianDigits(inputText),
                        fontSize = fs(46),
                        fontWeight = FontWeight.Black,
                        color = if (inputText.isEmpty()) palette.onSurfaceVariant else palette.primary,
                        textAlign = TextAlign.Center,
                        maxLines = 1
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = unitLabel,
                            fontSize = fs(16),
                            fontWeight = FontWeight.SemiBold,
                            color = palette.primary
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(palette.primary)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            UnitToggle(
                isRial = isInputRial,
                onToggle = { viewModel.toggleInputUnit() },
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(14.dp))

            // TASKS.md §5.2 — the documented quick-add keys.
            QuickAmountRow(
                amounts = DefaultQuickAmounts,
                onPick = { quick ->
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    viewModel.applyQuickAmount(quick.rialDelta)
                },
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(18.dp))

            Keypad(
                onDigit = { appendDigit(it) },
                onBackspace = { removeLastDigit() },
                onClear = { clearAll() },
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(8.dp))

            // DESIGN_SYSTEM.md §4.3 — the island replaces the old static result card on this screen.
            FloatingFinancialIsland(
                result = conversionResult,
                onSpeak = { viewModel.speechHelper.speak(it) },
                onShare = { text ->
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, text)
                    }
                    context.startActivity(Intent.createChooser(send, "اشتراک‌گذاری مبلغ"))
                },
            )

            Spacer(modifier = Modifier.height(20.dp))

            if (conversionResult != null) {
                PersianAmountCard(result = conversionResult!!, palette = palette)
            } else {
                GlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    backgroundColor = palette.surface.copy(alpha = 0.35f),
                    borderColor = palette.outline.copy(alpha = 0.2f)
                ) {
                    Text(
                        text = "برای مشاهده معادل، ابتدا مبلغی وارد کنید",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        fontSize = fs(14),
                        color = palette.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Button(
                onClick = {
                    viewModel.saveCurrentConversionToHistory()
                    scope.launch {
                        snackbarHostState.showSnackbar("مبلغ در تاریخچه ذخیره شد")
                    }
                },
                enabled = conversionResult != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.primary,
                    contentColor = palette.onPrimary,
                    disabledContainerColor = palette.primary.copy(alpha = 0.25f),
                    disabledContentColor = palette.onSurfaceVariant
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.Save,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "ذخیره در تاریخچه",
                    fontSize = fs(16),
                    fontWeight = FontWeight.Bold
                )
            }

            SnackbarHost(hostState = snackbarHostState)
        }
    }
}

/**
 * کلید تعویض واحد ورودی بین ریال و تومان.
 */
@Composable
private fun UnitToggle(
    isRial: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalThemeColors.current

    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(palette.glassBackground)
            .border(1.dp, palette.glassBorder, CircleShape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        UnitToggleChip(
            label = "ریال",
            selected = isRial,
            onClick = { if (!isRial) onToggle() },
            modifier = Modifier.weight(1f)
        )
        UnitToggleChip(
            label = "تومان",
            selected = !isRial,
            onClick = { if (isRial) onToggle() },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun UnitToggleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalThemeColors.current
    val containerColor by animateColorAsState(
        targetValue = if (selected) palette.primary else Color.Transparent,
        label = "unitChipContainer"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) palette.onPrimary else palette.onSurfaceVariant,
        label = "unitChipContent"
    )

    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(containerColor)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = fs(14),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = contentColor,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * کیپد عددی چهار ردیفی:
 * ردیف ۱: ۱ ۲ ۳
 * ردیف ۲: ۴ ۵ ۶
 * ردیف ۳: ۷ ۸ ۹
 * ردیف ۴: پاک کردن کامل | ۰ | ۰۰ | حذف رقم
 */
@Composable
private fun Keypad(
    onDigit: (String) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalThemeColors.current

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9")
        )
        rows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                row.forEach { digit ->
                    DigitKey(
                        label = PersianNumberUtil.toPersianDigits(digit),
                        onClick = { onDigit(digit) },
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1.6f)
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ActionKey(
                onClick = onClear,
                tint = Color(0xFFE57373),
                modifier = Modifier
                    .weight(1f)
                    .aspectRatio(1.6f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Delete,
                    contentDescription = "پاک کردن کامل ورودی",
                    tint = Color(0xFFE57373),
                    modifier = Modifier.size(22.dp)
                )
            }

            DigitKey(
                label = "۰",
                onClick = { onDigit("0") },
                modifier = Modifier
                    .weight(1f)
                    .aspectRatio(1.6f)
            )

            DigitKey(
                label = "۰۰",
                onClick = { onDigit("00") },
                modifier = Modifier
                    .weight(1f)
                    .aspectRatio(1.6f)
            )

            ActionKey(
                onClick = onBackspace,
                tint = palette.primary,
                modifier = Modifier
                    .weight(1f)
                    .aspectRatio(1.6f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Backspace,
                    contentDescription = "حذف آخرین رقم",
                    tint = palette.primary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun DigitKey(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalThemeColors.current

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(palette.glassBackground)
            .border(1.dp, palette.glassBorder, RoundedCornerShape(16.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = fs(26),
            fontWeight = FontWeight.Bold,
            color = palette.onSurface
        )
    }
}

@Composable
private fun ActionKey(
    onClick: () -> Unit,
    tint: Color,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(tint.copy(alpha = 0.12f))
            .border(
                BorderStroke(1.dp, tint.copy(alpha = 0.35f)),
                RoundedCornerShape(16.dp)
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        icon()
    }
}