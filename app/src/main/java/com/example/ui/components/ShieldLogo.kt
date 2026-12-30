package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.Cyan
import com.example.ui.theme.CyanBright
import com.example.ui.theme.CyanChamber
import com.example.ui.theme.CyanDeep
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val OuterRingColor = Color(0xFF173247)
private val DashedRingColor = Color(0xFF176274)
private val ShadowColor = Color(0xFF030A12)
private val InnerStrokeColor = Color(0xFF2AAFC0)
private val RimStrokeColor = Color(0xFF45E6E8)
private val BoltStrokeColor = Color(0xFFB8FFFF)

/**
 * Animated layered shield emblem ported directly from ShieldLogo in the Python console.
 * Uses drawWithCache + deferred State<Float> read so animation ticks never trigger recomposition
 * or allocate Path/Stroke/PathEffect objects per frame.
 */
@Composable
fun ShieldLogo(
    modifier: Modifier = Modifier,
    size: Dp = 46.dp
) {
    val description = stringResource(R.string.cd_shield_logo)
    val transition = rememberInfiniteTransition(label = "shield_logo")
    val phaseState: State<Float> = transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shield_phase"
    )
    val strokeRoundCap = remember { StrokeCap.Round }

    Spacer(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = description }
            .graphicsLayer()
            .drawWithCache {
                val s = this.size.minDimension
                val cx = this.size.width / 2f
                val cy = this.size.height / 2f

                fun buildShieldPath(
                    scaleX: Float,
                    topY: Float,
                    midY: Float,
                    botY: Float,
                    offset: Float = 0f
                ): Path = Path().apply {
                    moveTo(cx + offset, s * topY + offset)
                    lineTo(cx + s * scaleX + offset, s * (topY + 0.145f) + offset)
                    lineTo(cx + s * (scaleX - 0.04f) + offset, s * midY + offset)
                    lineTo(cx + offset, s * botY + offset)
                    lineTo(cx - s * (scaleX - 0.04f) + offset, s * midY + offset)
                    lineTo(cx - s * scaleX + offset, s * (topY + 0.145f) + offset)
                    close()
                }

                val shadowPath = buildShieldPath(0.33f, 0.11f, 0.52f, 0.91f, offset = s * 0.03f)
                val outerPath = buildShieldPath(0.33f, 0.11f, 0.52f, 0.91f)
                val innerPath = buildShieldPath(0.23f, 0.21f, 0.49f, 0.79f)
                val boltPath = Path().apply {
                    moveTo(cx + s * 0.06f, s * 0.29f)
                    lineTo(cx - s * 0.14f, s * 0.54f)
                    lineTo(cx - s * 0.02f, s * 0.54f)
                    lineTo(cx - s * 0.08f, s * 0.76f)
                    lineTo(cx + s * 0.16f, s * 0.48f)
                    lineTo(cx + s * 0.04f, s * 0.48f)
                    close()
                }

                val outerRingStroke = Stroke(width = s * 0.022f)
                val dashedRingStroke = Stroke(
                    width = s * 0.022f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(s * 0.045f, s * 0.095f))
                )
                val rimStroke = Stroke(width = s * 0.032f, join = StrokeJoin.Round)
                val innerStroke = Stroke(width = s * 0.02f, join = StrokeJoin.Round)
                val boltStroke = Stroke(width = s * 0.018f, join = StrokeJoin.Round)
                val center = Offset(cx, cy)
                val glintStart = Offset(cx - s * 0.15f, s * 0.25f)
                val glintEnd = Offset(cx - s * 0.04f, s * 0.17f)
                val orbitRadius = s * 0.39f
                val dotRadius = s * 0.048f

                onDrawBehind {
                    val phase = phaseState.value
                    val pulse = 0.5f + 0.5f * sin(phase)

                    drawCircle(
                        color = OuterRingColor,
                        radius = s * 0.44f,
                        center = center,
                        style = outerRingStroke
                    )
                    drawCircle(
                        color = DashedRingColor,
                        radius = s * 0.38f,
                        center = center,
                        style = dashedRingStroke
                    )

                    val ox = cx + orbitRadius * cos(phase)
                    val oy = cy + orbitRadius * sin(phase)
                    drawCircle(color = Cyan, radius = dotRadius, center = Offset(ox, oy))

                    drawPath(path = shadowPath, color = ShadowColor)
                    drawPath(path = outerPath, color = CyanDeep)
                    drawPath(path = outerPath, color = RimStrokeColor, style = rimStroke)
                    drawPath(path = innerPath, color = CyanChamber)
                    drawPath(path = innerPath, color = InnerStrokeColor, style = innerStroke)
                    drawPath(path = boltPath, color = CyanBright)
                    drawPath(path = boltPath, color = BoltStrokeColor, style = boltStroke)

                    drawLine(
                        color = BoltStrokeColor.copy(alpha = 0.55f + 0.45f * pulse),
                        start = glintStart,
                        end = glintEnd,
                        strokeWidth = if (pulse > 0.72f) s * 0.04f else s * 0.022f,
                        cap = strokeRoundCap
                    )
                }
            }
    )
}
