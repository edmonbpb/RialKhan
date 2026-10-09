package com.rialkhan.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.theme.MinTouchTarget
import com.rialkhan.app.ui.theme.Radius
import com.rialkhan.app.ui.theme.Space
import com.rialkhan.app.ui.theme.fs
import com.rialkhan.app.util.LiveVoicePhase
import com.rialkhan.app.util.micRouteNoticeFa
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * TASKS.md §5.3 — the animated sound waves shown while Live Voice Mode owns the microphone.
 * Bars react to the real recognizer level, so a silent room visibly stops moving.
 */
@Composable
fun VoiceWaveform(
    level: Float,
    active: Boolean,
    modifier: Modifier = Modifier,
    bars: Int = 18,
) {
    val palette = LocalThemeColors.current
    val idle = rememberInfiniteTransition(label = "idleWave")
    val idlePhase by idle.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
        label = "idlePhase",
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(bars) { index ->
            // Even indices mirror odd ones so the shape reads as a wave rather than noise.
            val shaped = if (index % 2 == 0) level else level * 0.65f
            val heightFraction = when {
                active && level > 0.01f -> 0.18f + shaped.coerceIn(0f, 1f) * 0.82f
                active -> 0.18f + idlePhase * 0.3f
                else -> 0.12f
            }
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height((44.dp * heightFraction).coerceAtLeast(4.dp))
                    .clip(RoundedCornerShape(2.dp))
                    .background(
                        if (index == bars / 2) palette.primary
                        else palette.primary.copy(alpha = 0.35f + heightFraction * 0.5f)
                    ),
            )
        }
    }
}

/** The live-voice control strip: one button toggles the hands-free loop, errors stay visible. */
@Composable
fun LiveVoicePanel(
    phase: LiveVoicePhase,
    level: Float,
    lastTranscript: String?,
    errorMessage: String?,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalThemeColors.current
    val active = phase != LiveVoicePhase.IDLE

    GlassSurface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget),
        shape = RoundedCornerShape(Radius.Large),
        backgroundColor = palette.surface.copy(alpha = 0.7f),
        borderColor = if (active) palette.primary.copy(alpha = 0.5f) else palette.outline,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Space.Medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                modifier = Modifier.size(MinTouchTarget),
                onClick = onToggle,
            ) {
                Icon(
                    imageVector = if (active) Icons.Rounded.Stop else Icons.Rounded.Mic,
                    contentDescription = if (active) "توقف مکالمهٔ صوتی" else "شروع مکالمهٔ صوتی",
                    tint = if (active) palette.errorColor else palette.primary,
                )
            }
            Spacer(modifier = Modifier.width(Space.Small))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = phase.label(),
                    fontSize = fs(13),
                    fontWeight = FontWeight.Bold,
                    color = palette.onSurface,
                )
                if (!lastTranscript.isNullOrBlank()) {
                    Text(
                        text = "شما: $lastTranscript",
                        fontSize = fs(11),
                        color = palette.onSurfaceVariant,
                        maxLines = 2,
                        textAlign = TextAlign.Start,
                    )
                }
                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        fontSize = fs(11),
                        color = palette.errorColor,
                    )
                }
                if (!active) {
                    // B-59 — the route sentence sits on the strip that carries the start key, so a
                    // person reads where the audio goes while the microphone is still shut, not after
                    // the press opened it. Same function the voice sheet renders: one state, one
                    // sentence. Measured: nothing in `app/src/main/java` mounts this panel today — B-51
                    // moved the start key into `ChatInputBar` — so this is the line travelling with the
                    // control, and the sheet is the surface a user actually sees.
                    Text(
                        text = micRouteNoticeFa(),
                        fontSize = fs(11),
                        color = palette.onSurfaceVariant,
                        textAlign = TextAlign.Start,
                    )
                }
                VoiceWaveform(level = level, active = active)
            }
        }
    }
}

private fun LiveVoicePhase.label(): String = when (this) {
    LiveVoicePhase.IDLE -> "حالت صوتی خاموش است"
    LiveVoicePhase.LISTENING -> "در حال شنیدن صدای شما…"
    LiveVoicePhase.THINKING -> "دستیار در حال پاسخ دادن است…"
    LiveVoicePhase.SPEAKING -> "پاسخ خوانده می‌شود"
}
