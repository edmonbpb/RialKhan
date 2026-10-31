package com.rialkhan.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rialkhan.app.domain.engine.PersianNumberUtil
import com.rialkhan.app.ui.components.AmountFigure
import com.rialkhan.app.ui.components.BentoGridDashboard
import com.rialkhan.app.ui.components.GlassSurface
import com.rialkhan.app.ui.components.NoticeBanner
import com.rialkhan.app.ui.components.NoticeTone
import com.rialkhan.app.ui.components.SelectChip
import com.rialkhan.app.ui.components.persianAmount
import com.rialkhan.app.ui.components.persianDigits
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.theme.MinTouchTarget
import com.rialkhan.app.ui.theme.Space
import com.rialkhan.app.ui.viewmodel.MainViewModel
import kotlinx.coroutines.launch
import com.rialkhan.app.ui.theme.fs
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import com.rialkhan.app.ui.components.DefaultQuickAmounts
import com.rialkhan.app.ui.components.FloatingFinancialIsland
import com.rialkhan.app.ui.components.QuickAmountRow
import com.rialkhan.app.util.voiceReadingMessageFa

private const val MAX_DIGITS = 15

/**
 * صفحه «تبدیل دستی» (Manual Input Screen).
 *
 * چیدمان کاملاً راست‌چین (RTL) است و ترتیب زیر، همان ترتیب نمایش روی صفحه است:
 * ۱. فیلد ورودی بزرگ با نمایش ارقام فارسی و جداکننده هزارگان، و شمارشگر زندهٔ صفرها در همان کارت.
 * ۲. کلید تعویض واحد ورودی بین «ریال» و «تومان».
 * ۳. نمایش نتیجه تبدیل از طریق [FloatingFinancialIsland].
 * ۴. داشبورد بنتوگرید که با یک لمس مبلغ را جایگزین می‌کند، نه اینکه به آن بیفزاید.
 * ۵. ردیف «افزودن به مبلغ فعلی» و کلیدهای میان‌بر صفر (PRD.md §4.2 / TASKS.md §2.1).
 * ۶. کیپد عددی ۰ تا ۹ به همراه کلید «۰۰»، «حذف رقم» (Backspace) و «پاک کردن کامل».
 * ۷. فیلد اختیاری «یادداشت»؛ متنش ستون notes همان ردیفی می‌شود که دکمهٔ زیر می‌سازد (T-16).
 * ۸. دکمه «ذخیره در تاریخچه» برای ثبت دائمی نتیجه در پایگاه داده محلی.
 *
 * پهنای محتوا در [com.rialkhan.app.MainActivity] با همان سقف ۷۶۰dp و وسط‌چین به این صفحه
 * می‌رسد، پس اینجا دوباره سقف گذاشته نمی‌شود.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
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

    // T-16 — the note a save writes, held by the screen that offers it and emptied once the save
    // lands, because a leftover note attached to the next amount is a wrong row in a permanent
    // history. The `notes` column has existed since the first schema; no screen ever wrote it.
    var noteText by remember { mutableStateOf("") }

    // One save in flight owns the button: without this a double tap writes the same row twice.
    var isSaving by remember { mutableStateOf(false) }

    val inputText by viewModel.manualInputText.collectAsStateWithLifecycle()
    val isInputRial by viewModel.isInputRial.collectAsStateWithLifecycle()
    val conversionResult by viewModel.manualConversionResult.collectAsStateWithLifecycle()
    val inputError by viewModel.manualInputError.collectAsStateWithLifecycle()

    // The 2026-10-18 voice contract — what the last read-aloud attempt ended as. The island only owns
    // the play control; the answer a refusal owes the reader is this screen's to show, and the words
    // are already written in `CloudVoicePlayer.kt` (`voiceReadingMessageFa`), the same flow the scan
    // card reads. Nothing here composes a new sentence and nothing is left unspoken-but-quiet: a
    // reading that did not happen lands as text under the amount.
    val readingOutcome by viewModel.speechHelper.readingOutcome.collectAsStateWithLifecycle()

    val unitLabel = if (isInputRial) "ریال" else "تومان"

    // T-9 — the digits the keypad is typing, echoed back the way the converter read them. The file's
    // own KDoc promises «نمایش ارقام فارسی و جداکننده هزارگان», but the echo printed the raw text:
    // fifteen digits without a separator are unreadable, and at fs(46) they do not fit the card, so
    // the tail was cut off — the user could be holding digits on screen that they could not see.
    // The grouped figure now comes from the parsed amount, i.e. from the same number the result
    // below is built from, and [AmountFigure] keeps it whole on the line. When the converter
    // refused the text there is no parsed figure to show, so the raw digits stay on screen with the
    // reason under them: what is there to read is what was typed, not a number invented for it.
    // This is the only place the raw field is read again, and it re-groups the digits in the unit
    // the field is already in — it never multiplies by ten, so the single-source rule on
    // [currentRialAmount] below still holds.
    val parsedEcho = if (inputText.isBlank()) null else PersianNumberUtil.parseAmount(inputText)
    val echoText = when {
        inputText.isEmpty() -> "۰"
        parsedEcho != null -> persianAmount(parsedEcho)
        else -> PersianNumberUtil.toPersianDigits(inputText)
    }

    // T-26 — the scroll position, and the anchor that keeps it.
    //
    // Nothing here loses the ScrollState object: it is remembered once, in the screen body, above
    // every branch that the amount can take. What moved was the *content*. The result cluster is the
    // only block on this screen whose height depends on the amount — absent while the field is
    // empty, and the island plus the words card the moment a figure appears — so every chip press
    // pushed the bento tiles, the quick chips, the zero keys and the keypad down by roughly a
    // viewport. Holding the same offset while content above grows shows the user content from
    // further up the page, which on the SM-A155F read exactly as «the list jumped back to the top».
    // That “difference, then move by it” is no longer restated here. `scrollAnchorShift` answers
    // what a re-measurement contributes and `anchoredScrollOffset` answers where the offset lands;
    // both are top-level functions in ScrollAnchor.kt, so a plain JVM test can execute them. This
    // block keeps only the state that feeds the two of them.
    val scrollState = rememberScrollState()
    val clusterHeightPx = remember { intArrayOf(-1) }
    val clusterShift = remember { mutableIntStateOf(0) }
    LaunchedEffect(clusterShift.intValue) {
        val shift = clusterShift.intValue
        if (shift != 0) {
            clusterShift.intValue = 0
            // Only once the user has actually scrolled. At the top there is nothing above the
            // viewport to compensate for, and pushing them down would be a jump of its own.
            if (scrollState.value > 0) {
                scrollState.animateScrollTo(
                    anchoredScrollOffset(scrollState.value, shift, scrollState.maxValue)
                )
            }
        }
    }

    // Rial-first, and from one source only: the converter result is what the result card prints, so
    // the zero counter and the invoice card are read from the same number and cannot drift from it.
    // No *converted* amount is re-derived from the raw text here — a second parse is where a 10x
    // unit error would enter. (The T-9 echo above reads the field again, but only to group the
    // digits in the unit they were typed in; it never multiplies by ten.)
    val currentRialAmount = conversionResult?.rialAmount ?: 0L

    fun shareText(text: String, chooserTitle: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(send, chooserTitle))
    }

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
                .verticalScroll(scrollState)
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
                    AmountFigure(
                        text = echoText,
                        color = if (inputText.isEmpty()) palette.onSurfaceVariant else palette.primary,
                        maxFontSize = 46,
                        minFontSize = 18,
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

                    // T-5 — the reason the converter refused what is in the field, printed next to
                    // the digits it refused. No result, no words card, no save button and no spoken
                    // reading is offered for an input that was not read: the screen shows the
                    // unknown rather than the «صفر تومان» that the old `?: 0L` produced.
                    val refusal = inputError
                    if (refusal != null) {
                        Spacer(modifier = Modifier.height(Space.Medium))
                        NoticeBanner(
                            text = refusal,
                            tone = NoticeTone.Blocked,
                        )
                    }

                    // PRD.md §4.2 / TASKS.md §2.1 — the live zero counter. The engine's own string is
                    // rendered verbatim and nothing is composed around it: a single-digit amount
                    // returns SINGLE_DIGIT_LABEL and an out-of-table one returns
                    // UNSUPPORTED_SCALE_MARKER, so the screen can never invent a «۰ صفر» for a number
                    // that has no meaningful zero. It rides on the conversion result rather than on the
                    // raw digits, so an input the converter refused cannot be labelled «یک رقم».
                    if (conversionResult != null) {
                        Spacer(modifier = Modifier.height(Space.Medium))
                        Text(
                            text = "شمارشگر صفرها: " +
                                PersianNumberUtil.zeroCountDescription(currentRialAmount),
                            fontSize = fs(13),
                            color = palette.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            lineHeight = fs(20),
                            modifier = Modifier.fillMaxWidth(),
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
            Spacer(modifier = Modifier.height(18.dp))

            // T-15 — PRD §4.2 promises the amount arriving as «رقم یا متن», and until now the only way
            // in was the keypad: a figure copied from an SMS, a chat or another app had to be retyped
            // digit by digit, which is exactly where a wrong digit comes from. The field writes the
            // same state the keypad writes, so there is still one amount on screen and one source for
            // it. Nothing truncates a paste — silently dropping the tail of a pasted number is the same
            // class of defect as the clipped headline in T-1 — and text the engine cannot read is
            // refused out loud, the way T-5 made the keypad do.
            OutlinedTextField(
                value = inputText,
                onValueChange = { raw -> viewModel.onManualInputChanged(raw) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MinTouchTarget),
                label = { Text("تایپ یا چسباندن مبلغ") },
                placeholder = { Text("مثلاً ۱۲٬۵۰۰٬۰۰۰") },
                trailingIcon = {
                    Text(
                        text = unitLabel,
                        fontSize = fs(16),
                        color = palette.onSurfaceVariant,
                        modifier = Modifier.padding(end = Space.Large),
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(18.dp),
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

            Spacer(modifier = Modifier.height(18.dp))

            Keypad(
                onDigit = { appendDigit(it) },
                onBackspace = { removeLastDigit() },
                onClear = { clearAll() },
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(8.dp))



            // T-26 — the measured block is the scroll anchor: whatever height it gains or loses is
            // handed back to the scroll offset, so the keypad under it does not move.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { size ->
                        val previousHeight = clusterHeightPx[0]
                        clusterHeightPx[0] = size.height
                        clusterShift.intValue += scrollAnchorShift(previousHeight, size.height)
                    },
            ) {
                // The order here is the one B-50 asked for and ManualScreenOrderTest guards: the
                // keypad is composed ABOVE this cluster, so the result card follows the keypad rather
                // than sitting between the input and it. Read that guard before moving anything here.
                // DESIGN_SYSTEM.md §4.3 -- the island replaces the old static result card on this screen.
                FloatingFinancialIsland(
                    result = conversionResult,
                    // The 2026-10-18 voice contract, item A1 -- this app is online-only, so a figure is
                    // never voiced by the handset's own engine. The amount goes to
                    // `SpeechHelper.speakCloudFirst`, the route `ScanScreen` already uses: Google's
                    // voice, fetched with the key this user typed in Settings. The two-frequency cue
                    // promised by PRD.md §4.4 is not lost -- `speakCloudFirst` hands a fetched take to
                    // `playCloudReading`, and that still plays the chime first. `ManualScreenVoiceRouteTest`
                    // pins this wiring, because the old `speakWithChime` here survived every check
                    // this repository had.
                    onSpeak = { text -> viewModel.speechHelper.speakCloudFirst(text) },
                    onShare = { text -> shareText(text, "اشتراک‌گذاری مبلغ") },
                )

                // The 2026-10-18 voice contract, item A2 -- the reason a reading did not happen, shown
                // where it was asked for. `voiceReadingMessageFa` answers `null` for the outcomes that
                // owe nothing (nothing attempted, stopped, played, or accepted by a device with no cloud
                // voice wired in), and a sentence for every refusal: no key, a blocked region, no
                // connection, a rejected request, an empty take, a dead player. The banner sits inside
                // the measured cluster above, so it cannot shove the keypad off the screen.
                voiceReadingMessageFa(readingOutcome)?.let { reason ->
                    NoticeBanner(
                        text = reason,
                        tone = NoticeTone.Blocked,
                    )
                }

                // B-50: one result card, not two. FloatingFinancialIsland hides itself when there is
                // no result (AnimatedVisibility(visible = result != null)), so this prompt is the only
                // thing that tells a reader to type an amount first. The PersianAmountCard that used
                // to sit here printed the same conversionResult a second time; it stays for ScanScreen.
                if (conversionResult == null) {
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
            }

            Spacer(modifier = Modifier.height(20.dp))

            // DEFECT 1 — moved below the result cluster, nothing inside it changed.
            // PRD.md §4.2 — the bento grid. A tile emits Rial and REPLACES the amount, so it goes to
            // setManualAmountFromRial and never to applyQuickAmount, which adds to it.
            BentoGridDashboard(
                onAmountSelected = { rialAmount ->
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    viewModel.setManualAmountFromRial(rialAmount)
                },
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(Space.Large))

            // TASKS.md §5.2 — the documented quick-add keys, kept beside the grid they differ from:
            // these deltas add to what is already typed, the tiles above set it. The caption is the
            // only thing that tells a reader which of the two lists does which.
            Text(
                text = "افزودن به مبلغ فعلی",
                fontSize = fs(13),
                fontWeight = FontWeight.Bold,
                color = palette.onSurface,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(Space.Small))

            QuickAmountRow(
                amounts = DefaultQuickAmounts,
                onPick = { quick ->
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    viewModel.applyQuickAmount(quick.rialDelta)
                },
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(Space.Large))

            // TASKS.md §2.1 — the zero-shortcut keys, next to the keypad because they rewrite the
            // digits the keypad is typing.
            ZeroShortcutRow(
                onPick = { key ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    // The engine result goes through unchanged. Re-clamping it to MAX_DIGITS here
                    // would drop a trailing zero, and a dropped zero is the 10x error this product
                    // exists to prevent; applyZeroShortcut already stops at Long.MAX_VALUE.
                    viewModel.onManualInputChanged(
                        PersianNumberUtil.applyZeroShortcut(inputText, key)
                    )
                },
                modifier = Modifier.fillMaxWidth()
            )

            // T-16 — PRD persona 3 promises notes on saved transactions. Optional, and the only thing
            // it decides is the `notes` column of the row the buttons below write.
            OutlinedTextField(
                value = noteText,
                onValueChange = { noteText = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MinTouchTarget),
                label = { Text("یادداشت (اختیاری)") },
                placeholder = { Text("مثلاً خرید هفتگی") },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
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

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = {
                    if (isSaving) return@Button
                    isSaving = true
                    scope.launch {
                        val id = try {
                            viewModel.saveCurrentConversionToHistory(noteText)
                        } finally {
                            isSaving = false
                        }
                        if (id <= 0L) {
                            snackbarHostState.showSnackbar("ذخیره نشد؛ دوباره تلاش کنید.")
                            return@launch
                        }
                        noteText = ""
                        snackbarHostState.showSnackbar("مبلغ در تاریخچه ذخیره شد")
                    }
                },
                enabled = conversionResult != null && !isSaving,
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


        }
    }
}

/**
 * PRD.md §4.2 / TASKS.md §2.1 — the zero-shortcut keys.
 *
 * Every chip is a pure rewrite of the digits the keypad is typing: [PersianNumberUtil.applyZeroShortcut]
 * is the only thing that decides the result, so a chip can never append more zeros than the engine
 * allows, and the labels are the engine's own ([PersianNumberUtil.ZeroShortcut.labelFa]) rather than
 * text written next to a number that could drift from it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ZeroShortcutRow(
    onPick: (PersianNumberUtil.ZeroShortcut) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalThemeColors.current

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "کلیدهای صفر",
            fontSize = fs(13),
            fontWeight = FontWeight.Bold,
            color = palette.onSurface,
        )

        Spacer(modifier = Modifier.height(Space.Small))

        // FlowRow, not a Row: six labels at 130 % font scale would otherwise squeeze each other,
        // and a chip that cannot be tapped is worse than a chip that wraps.
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.Small),
            verticalArrangement = Arrangement.spacedBy(Space.Small),
        ) {
            PersianNumberUtil.ZeroShortcut.entries.forEach { key ->
                SelectChip(
                    label = key.labelFa,
                    selected = false,
                    onClick = { onPick(key) },
                    modifier = Modifier.heightIn(min = MinTouchTarget),
                )
            }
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
            // X1.3 — the chip measured ~40dp tall, under the 48dp minimum touch target.
            .heightIn(min = MinTouchTarget)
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
                        label = persianDigits(digit),
                        testKey = digit,
                        onClick = { onDigit(digit) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = MinTouchTarget)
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
                    .heightIn(min = MinTouchTarget)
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
                testKey = "0",
                onClick = { onDigit("0") },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = MinTouchTarget)
                    .aspectRatio(1.6f)
            )

            DigitKey(
                label = "۰۰",
                testKey = "00",
                onClick = { onDigit("00") },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = MinTouchTarget)
                    .aspectRatio(1.6f)
            )

            ActionKey(
                onClick = onBackspace,
                tint = palette.primary,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = MinTouchTarget)
                    .aspectRatio(1.6f)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Backspace,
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
    testKey: String,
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
            )
            // The key's label is a child of the clickable box, so TalkBack reached this node with no
            // text of its own and announced an unlabelled button; merging also gives the instrumented
            // tests one stable handle per key instead of matching a bare «۰» that the amount display
            // shows too.
            .semantics(mergeDescendants = true) {
                contentDescription = label
                testTag = "key_$testKey"
            },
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