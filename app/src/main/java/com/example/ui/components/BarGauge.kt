package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.Bg
import com.example.ui.theme.Border
import com.example.ui.theme.TrackBg

/**
 * Segmented instrument bar gauge matching BarGauge in the desktop Python console.
 * Defers animated fraction read into onDrawBehind so ticks skip recomposition.
 */
@Composable
fun BarGauge(
    fraction: Float,
    color: Color,
    modifier: Modifier = Modifier,
    height: Dp = 12.dp
) {
    val clamped = fraction.coerceIn(0f, 1f)
    val animatedFracState: State<Float> = animateFloatAsState(
        targetValue = clamped,
        animationSpec = tween(durationMillis = 320),
        label = "bar_gauge_frac"
    )

    Spacer(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .drawWithCache {
                val w = size.width
                val h = size.height
                val radiusPx = 2.dp.toPx()
                val radius = CornerRadius(radiusPx, radiusPx)
                val borderStroke = Stroke(width = 1.dp.toPx())
                val sheenWidth = 1.dp.toPx()
                val tickXs = floatArrayOf(w * 0.25f, w * 0.5f, w * 0.75f)
                val tickColor = Bg.copy(alpha = 0.75f)
                val sheenColor = Color.White.copy(alpha = 0.25f)
                val trackTopLeft = Offset(0f, 1f)
                val trackSize = Size(w, h - 2f)
                val fillTopLeft = Offset(1f, 2f)

                onDrawBehind {
                    val frac = animatedFracState.value
                    drawRoundRect(
                        color = TrackBg,
                        topLeft = trackTopLeft,
                        size = trackSize,
                        cornerRadius = radius
                    )
                    drawRoundRect(
                        color = Border,
                        topLeft = trackTopLeft,
                        size = trackSize,
                        cornerRadius = radius,
                        style = borderStroke
                    )

                    val fillW = (w - 2f) * frac
                    if (fillW > 2f) {
                        drawRoundRect(
                            color = color,
                            topLeft = fillTopLeft,
                            size = Size(fillW, h - 4f),
                            cornerRadius = radius
                        )
                        drawLine(
                            color = sheenColor,
                            start = Offset(3f, 3.5f),
                            end = Offset((fillW - 2f).coerceAtLeast(3f), 3.5f),
                            strokeWidth = sheenWidth
                        )
                    }

                    for (x in tickXs) {
                        drawLine(
                            color = tickColor,
                            start = Offset(x, 1f),
                            end = Offset(x, h - 1f),
                            strokeWidth = sheenWidth
                        )
                    }
                }
            }
    )
}
