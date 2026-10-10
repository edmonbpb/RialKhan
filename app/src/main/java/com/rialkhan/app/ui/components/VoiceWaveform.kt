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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.rialkhan.app.ui.theme.LocalThemeColors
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
