package com.rialkhan.app.ui.components

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.theme.MinTouchTarget
import com.rialkhan.app.ui.theme.Radius
import com.rialkhan.app.ui.theme.Space
import com.rialkhan.app.ui.theme.fs
import com.rialkhan.app.util.ChimeOutcome
import com.rialkhan.app.util.ChimePlayer
import com.rialkhan.app.util.OpenTtsSettingsLabelFa
import com.rialkhan.app.util.SpeechHelper
import com.rialkhan.app.util.TtsSettingsAction
import com.rialkhan.app.util.TtsSettingsPageFailedFa
import com.rialkhan.app.util.VoiceSettingsAction
import com.rialkhan.app.util.chimeOutcomeMessageFa
import com.rialkhan.app.util.micRouteNoticeFa
import com.rialkhan.app.util.voiceAvailabilityMessage
import com.rialkhan.app.util.voiceReadingPossible
import com.rialkhan.app.util.voiceSettingsAction
import java.util.Locale

/** PRD.md §4.4 — the amount the «خوانش نمونه» button speaks when the caller supplies no text. */
const val VoiceSampleSentence = "یک میلیارد و پانصد و بیست میلیون تومان"

private val VoicePitchRange = SpeechHelper.MinPitch..SpeechHelper.MaxPitch
private val VoiceRateRange = SpeechHelper.MinRate..SpeechHelper.MaxRate

/**
 * PRD.md §4.4 / DESIGN_SYSTEM.md §5.4 — the voice customisation sheet: pitch, rate, a chime test
 * and a spoken sample.
 *
 * Deliberately stateless about *where* the values come from: it takes the current numbers and the
 * callbacks, so the ViewModel can persist them, apply them to [SpeechHelper] and fire the chime
 * without this composable knowing any of that exists. Local `remember` state only tracks the drag,
 * committing on release, which is how the existing rate slider behaves.
 *
 * The two things it reads for itself are the engine's availability (T-22) and the last chime
 * outcome (B-24): the sheet is mounted by the settings screen with no helper in scope, and taking
 * either as a parameter would have left its default value free to claim a sound the device never
 * made.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceCustomizationSheet(
    pitch: Float,
    rate: Float,
    onPitchChange: (Float) -> Unit,
    onRateChange: (Float) -> Unit,
    onPlayChime: () -> Unit,
    onSpeakSample: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    sampleText: String = VoiceSampleSentence,
) {
    val palette = LocalThemeColors.current
    // No partial stop: five controls must all be reachable without the user dragging the sheet.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // T-22 — the decision itself is the pure `voiceAvailabilityMessage` / `voiceReadingPossible`
    // pair in SpeechHelper.kt, so it can be pinned without a device; this only renders it.
    val availability by SpeechHelper.currentVoiceAvailability.collectAsStateWithLifecycle()
    val availabilityNotice = voiceAvailabilityMessage(availability)

    // B-24 — same shape for the chime: the outcome is produced by the AudioTrack path itself, in
    // ChimePlayer, and `chimeOutcomeMessageFa` is the pure wording of it. Nothing here decides
    // whether a chime worked; a banner appears only once an attempt has reported something.
    val chimeOutcome by ChimePlayer.lastAttempt.collectAsStateWithLifecycle()
    val chimeNotice = chimeOutcomeMessageFa(chimeOutcome)

    // B-53 — the banner below tells the user to load the Persian voice in the engine's settings; this
    // is the way out of that sentence. The control lives here, in the sheet that shows the advice,
    // because an instruction the app never gives a route for is the dead end the register filed.
    val context = LocalContext.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
        sheetState = sheetState,
        containerColor = palette.surface,
        contentColor = palette.onSurface,
    ) {
        var pitchValue by remember(pitch) { mutableStateOf(pitch) }
        var rateValue by remember(rate) { mutableStateOf(rate) }
        // B-53 — set only by a press that found no such page on this ROM, so the banner below can
        // never claim a jump the user did not ask for.
        var settingsJumpFailure by remember { mutableStateOf<String?>(null) }

        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Space.Large)
                    .padding(bottom = Space.X2L),
                verticalArrangement = Arrangement.spacedBy(Space.Large),
            ) {
                Text(
                    text = "تنظیم صدای خوانش",
                    fontSize = fs(18),
                    fontWeight = FontWeight.Bold,
                    color = palette.onSurface,
                    textAlign = TextAlign.Start,
                    modifier = Modifier.fillMaxWidth(),
                )

                NoticeBanner(
                    text = "پیش از هر خوانش، زنگ ملایم دو فرکانسی ۸۰۰ و ۱۰۵۰ هرتز با هاله اکو پخش می‌شود.",
                    tone = NoticeTone.Idle,
                )

                // B-59 — where the voice goes, on the surface the register names, above every control,
                // so it is read before a press rather than after. Not a copy of the sign-in door's line:
                // both render `micRouteNoticeFa()`, and a guest who passed the door once never returns to
                // it before opening the microphone. Rendered unconditionally, because the sheet having
                // nothing to say here is the silence the row was filed for.
                NoticeBanner(
                    text = micRouteNoticeFa(context),
                    tone = NoticeTone.Warn,
                )

                SheetSlider(
                    label = "زیروبمی صدا",
                    value = pitchValue,
                    range = VoicePitchRange,
                    onDrag = { pitchValue = it },
                    onCommit = {
                        val safe = clampTo(it, VoicePitchRange)
                        pitchValue = safe
                        onPitchChange(safe)
                    },
                )

                SheetSlider(
                    label = "سرعت خوانش",
                    value = rateValue,
                    range = VoiceRateRange,
                    onDrag = { rateValue = it },
                    onCommit = {
                        val safe = clampTo(it, VoiceRateRange)
                        rateValue = safe
                        onRateChange(safe)
                    },
                )

                Button(
                    onClick = onPlayChime,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MinTouchTarget),
                    shape = RoundedCornerShape(Radius.Medium),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.primary,
                        contentColor = palette.onPrimary,
                    ),
                ) {
                    Text(
                        text = "پخش زنگ آزمایش",
                        fontSize = fs(14),
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = Space.Micro),
                    )
                }

                // B-24 — one line under the button that produced it. `Idle` rather than `Ok` on
                // purpose: the audio system accepting and starting a track is not the same fact as a
                // sound reaching the speaker, and only an ear (B-11) can settle that half.
                if (chimeNotice != null) {
                    NoticeBanner(
                        text = chimeNotice,
                        tone = if (chimeOutcome == ChimeOutcome.Played) {
                            NoticeTone.Idle
                        } else {
                            NoticeTone.Blocked
                        },
                    )
                }

                // T-22 — the sample button sits directly under the reason it is quiet, so a muted
                // device explains itself instead of answering the press with silence. The chime above
                // it stays live on purpose: ChimePlayer renders it through `AudioTrack`, which no
                // missing TTS engine can silence.
                if (availabilityNotice != null) {
                    NoticeBanner(
                        text = availabilityNotice,
                        tone = if (availability == SpeechHelper.VoiceAvailability.NotChecked) {
                            NoticeTone.Idle
                        } else {
                            NoticeTone.Blocked
                        },
                    )
                }

                // B-53 — the way out of the sentence directly above, offered only for a state
                // [voiceSettingsAction] calls fixable: an engine still coming up has nothing to
                // install, and a control for it would be noise beside five real ones.
                if (voiceSettingsAction(availability) == VoiceSettingsAction.OpenTtsSettings) {
                    OutlinedButton(
                        onClick = {
                            // B-53 — a ROM with no such page has to say so on screen: a control that
                            // does nothing is worse than the text it replaced. `Exception`, not
                            // `Throwable`, so a genuine `Error` still reaches logcat (B-36's rule), and
                            // the platform's own message stays out of the Persian banner (B-43's rule).
                            settingsJumpFailure = null
                            try {
                                context.startActivity(Intent(TtsSettingsAction))
                            } catch (error: Exception) {
                                settingsJumpFailure = TtsSettingsPageFailedFa
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = MinTouchTarget),
                        shape = RoundedCornerShape(Radius.Medium),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.primary),
                        border = BorderStroke(1.dp, palette.outline),
                    ) {
                        Text(
                            text = OpenTtsSettingsLabelFa,
                            fontSize = fs(14),
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = Space.Micro),
                        )
                    }

                    settingsJumpFailure?.let { reason ->
                        NoticeBanner(text = reason, tone = NoticeTone.Blocked)
                    }
                }

                OutlinedButton(
                    onClick = { onSpeakSample(sampleText) },
                    // T-22 — pressable only when a press can actually make a sound.
                    enabled = voiceReadingPossible(availability),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MinTouchTarget),
                    shape = RoundedCornerShape(Radius.Medium),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.primary),
                    border = BorderStroke(1.dp, palette.outline),
                ) {
                    Text(
                        text = "خوانش نمونه",
                        fontSize = fs(14),
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = Space.Micro),
                    )
                }

                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MinTouchTarget),
                    shape = RoundedCornerShape(Radius.Medium),
                    backgroundColor = palette.surfaceVariant.copy(alpha = 0.55f),
                ) {
                    Text(
                        text = "پیش‌نمایش: مبلغ با زیروبمی ${formatVoiceValue(pitchValue)} و سرعت " +
                            "${formatVoiceValue(rateValue)} برابر خوانده می‌شود.",
                        fontSize = fs(13),
                        color = palette.onSurface,
                        lineHeight = fs(20),
                        textAlign = TextAlign.Start,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(Space.Medium),
                    )
                }
            }
        }
    }
}

/**
 * Label, live value and the slider on a [MinTouchTarget] row: the Material slider track is far
 * thinner than 48dp, so the height floor goes on the row, not on the slider itself.
 */
@Composable
private fun SheetSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onDrag: (Float) -> Unit,
    onCommit: (Float) -> Unit,
) {
    val palette = LocalThemeColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                fontSize = fs(13),
                fontWeight = FontWeight.SemiBold,
                color = palette.onSurface,
                textAlign = TextAlign.Start,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = Space.Small),
            )
            Text(
                text = formatVoiceValue(value),
                fontSize = fs(13),
                fontWeight = FontWeight.Bold,
                color = palette.primary,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MinTouchTarget),
            contentAlignment = Alignment.Center,
        ) {
            Slider(
                value = clampTo(value, range),
                onValueChange = onDrag,
                valueRange = range,
                onValueChangeFinished = { onCommit(value) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * The one place a pitch or rate float becomes the figure a user reads.
 *
 * `Locale.US` is inside the `String.format` because that is what guarantees the *machine* string
 * carries a dot and not the device's comma; the glyph and separator mapping of
 * [persianDecimalDigits] runs on the result, after it. Left to the device locale, `%.1f` on a
 * fa/AR handset answers with Arabic-Indic glyphs *and* a comma decimal, so the same setting reached
 * the user differently per device.
 *
 * [decimals] is only how many places a site already showed - two beside the sliders, one on the
 * settings row - never a re-rounding of the value.
 */
internal fun formatVoiceValue(value: Float, decimals: Int = 2): String =
    persianDecimalDigits(String.format(Locale.US, "%.${decimals}f", value))

private fun clampTo(value: Float, range: ClosedFloatingPointRange<Float>): Float =
    if (value < range.start) range.start else if (value > range.endInclusive) range.endInclusive else value
