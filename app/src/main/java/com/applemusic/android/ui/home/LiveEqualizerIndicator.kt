package com.applemusic.android.ui.home

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

data class NowPlayingTrackSnapshot(
    val id: String? = null,
    val catalogId: String? = null,
    val title: String? = null,
    val isPlaying: Boolean = false
) {
    fun matches(trackId: String?, trackCatalogId: String?): Boolean {
        if (id.isNullOrBlank() && catalogId.isNullOrBlank()) return false
        if (!trackId.isNullOrBlank() && (trackId == id || trackId == catalogId)) return true
        if (!trackCatalogId.isNullOrBlank() && (trackCatalogId == id || trackCatalogId == catalogId)) return true
        return false
    }
}

val LocalNowPlayingTrack = compositionLocalOf { NowPlayingTrackSnapshot() }

/**
 * Ecualizador animado de 3 barras estilo Apple Music para indicar la canción que está sonando.
 * Cuando está en pausa las barras descansan quietas en un nivel bajo.
 */
@Composable
fun LiveEqualizerBars(
    isPlaying: Boolean,
    color: Color,
    barHeight: Dp = 15.dp,
    barWidth: Dp = 3.dp,
    modifier: Modifier = Modifier
) {
    val bar1: Float
    val bar2: Float
    val bar3: Float
    if (isPlaying) {
        val transition = rememberInfiniteTransition(label = "live_eq")
        val a1 by transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 420, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eq_b1"
        )
        val a2 by transition.animateFloat(
            initialValue = 0.90f,
            targetValue = 0.30f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 520, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eq_b2"
        )
        val a3 by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 360, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eq_b3"
        )
        bar1 = a1
        bar2 = a2
        bar3 = a3
    } else {
        bar1 = 0.28f
        bar2 = 0.42f
        bar3 = 0.24f
    }

    Row(
        modifier = modifier.height(barHeight),
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        listOf(bar1, bar2, bar3).forEach { fraction ->
            Box(
                modifier = Modifier
                    .width(barWidth)
                    .fillMaxHeight(fraction.coerceIn(0.18f, 1f))
                    .clip(RoundedCornerShape(barWidth))
                    .background(color)
            )
        }
    }
}
