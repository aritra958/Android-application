package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.BatshieldConstants
import com.example.ui.theme.Amber
import com.example.ui.theme.ArcTrack
import com.example.ui.theme.Border
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.Muted
import com.example.ui.theme.Red
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.ui.theme.Subtle
import com.example.ui.theme.TickInactive
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private val HaloOuterColor = Color(0xFF182638)
private val ScaleTrackColor = Color(0xFF34455D)
private val DialLabelColor = Color(0xFF9AACC2)
private val NeedleColor = Color(0xFFF4FAFF)
private val NeedleShadowColor = Color(0xFF03070D)
private val PivotRimColor = Color(0xFFDDFBFF)

private val DialLabelValues = intArrayOf(0, 250, 500, 750, 1000)
private val ScaleLabelValues = intArrayOf(0, 200, 400, 600, 800, 1000)
private val TickCos = FloatArray(51) { i -> cos(Math.toRadians(225.0 - 270.0 * (i / 50.0))).toFloat() }
private val TickSin = FloatArray(51) { i -> sin(Math.toRadians(225.0 - 270.0 * (i / 50.0))).toFloat() }

/**
 * Animated MQ-2 Gas Sensor instrument dial (0–1000 display scale, 0–4095 raw ADC, NOT PPM).
 * Optimized for locked 60/120fps:
 * - Pre-computes trig tables, strokes, and TextLayoutResults in remember/drawWithCache
 * - Defers animated needle & pulse reads into onDrawBehind (zero recomposition per tick)
 * - Runs infinite alert pulse only while isAlert is true
 */
@Composable
fun GasDialGauge(
    mq2Filtered: Int,
    mq2Raw: Int,
    gasState: String,
    accentColor: Color,
    isAlert: Boolean,
    modifier: Modifier = Modifier
) {
    val targetFraction = (mq2Filtered / BatshieldConstants.GAS_DIAL_MAX.toFloat()).coerceIn(0f, 1f)
    val animatedFracState: State<Float> = animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 120f),
        label = "mq2_needle"
    )

    val idlePulseState = remember { mutableFloatStateOf(0f) }
    val pulsePhaseState: State<Float> = if (isAlert) {
        val transition = rememberInfiniteTransition(label = "mq2_alert")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "mq2_pulse"
        )
    } else {
        idlePulseState
    }

    val textMeasurer = rememberTextMeasurer()
    val cd = stringResource(R.string.cd_gas_dial)
    val valueText = if (gasState == "STANDBY") "--%" else "%.1f%%".format(targetFraction * 100f)
    val rawText = "FIRMWARE AVG  %,d / %,d".format(mq2Raw, BatshieldConstants.GAS_ADC_MAX)
    val valueColor = if (gasState == "STANDBY") Muted else accentColor

    // Cache static label measurements once instead of calling textMeasurer on every frame
    val dialLabelLayouts = remember(textMeasurer) {
        val style = TextStyle(
            color = DialLabelColor,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 8.sp
        )
        DialLabelValues.map { v -> v to textMeasurer.measure(v.toString(), style = style) }
    }
    val scaleLabelLayouts = remember(textMeasurer) {
        val style = TextStyle(
            color = Subtle,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 8.sp
        )
        ScaleLabelValues.map { v -> v to textMeasurer.measure(v.toString(), style = style) }
    }
    val valueLayout = remember(textMeasurer, valueText, valueColor) {
        textMeasurer.measure(
            valueText,
            style = TextStyle(
                color = valueColor,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp
            )
        )
    }
    val stateLayout = remember(textMeasurer, gasState, accentColor) {
        textMeasurer.measure(
            gasState,
            style = TextStyle(
                color = accentColor,
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 9.sp,
                letterSpacing = 0.8.sp
            )
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = "$cd: $gasState, $valueText, $rawText" },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.mq2_header_left),
                color = Muted,
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 9.sp,
                letterSpacing = 0.4.sp
            )
            Text(
                text = stringResource(R.string.mq2_header_right),
                color = Subtle,
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 9.sp
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .graphicsLayer()
                .drawWithCache {
                    val w = size.width
                    val cx = w * 0.5f
                    val radius = min(w * 0.29f, 74.dp.toPx())
                    val cy = radius + 24.dp.toPx()
                    val center = Offset(cx, cy)

                    val arcTopLeft = Offset(cx - radius, cy - radius)
                    val arcSize = Size(radius * 2f, radius * 2f)
                    val innerR = radius - 6.dp.toPx()
                    val innerTopLeft = Offset(cx - innerR, cy - innerR)
                    val innerSize = Size(innerR * 2f, innerR * 2f)

                    val arcStroke = Stroke(width = 9.dp.toPx(), cap = StrokeCap.Round)
                    val innerArcStroke = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round)
                    val haloOuterStroke = Stroke(width = 1.dp.toPx())
                    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 10f))
                    val haloDashStroke = Stroke(
                        width = if (isAlert) 2.dp.toPx() else 1.dp.toPx(),
                        pathEffect = dashEffect
                    )
                    val alertPulseStroke = Stroke(width = 1.5.dp.toPx())
                    val rimStroke = Stroke(width = 1.dp.toPx())

                    val majorTickWidth = 2.dp.toPx()
                    val minorTickWidth = 1.dp.toPx()
                    val r1Major = radius + 1.dp.toPx()
                    val r2Major = radius + 11.dp.toPx()
                    val r1Minor = radius + 3.dp.toPx()
                    val r2Minor = radius + 7.dp.toPx()

                    val tickStarts = Array(51) { i ->
                        val r1 = if (i % 5 == 0) r1Major else r1Minor
                        Offset(cx + r1 * TickCos[i], cy - r1 * TickSin[i])
                    }
                    val tickEnds = Array(51) { i ->
                        val r2 = if (i % 5 == 0) r2Major else r2Minor
                        Offset(cx + r2 * TickCos[i], cy - r2 * TickSin[i])
                    }

                    val labelR = radius - 19.dp.toPx()
                    val dialLabelPositions = dialLabelLayouts.map { (v, layout) ->
                        val part = v / BatshieldConstants.GAS_DIAL_MAX.toFloat()
                        val angleRad = Math.toRadians(225.0 - 270.0 * part)
                        Offset(
                            cx + labelR * cos(angleRad).toFloat() - layout.size.width / 2f,
                            cy - labelR * sin(angleRad).toFloat() - layout.size.height / 2f
                        ) to layout
                    }

                    val needleR = radius - 14.dp.toPx()
                    val needleShadowOffset = Offset(1.5.dp.toPx(), 2.dp.toPx())
                    val needleShadowW = 4.5.dp.toPx()
                    val needleW = 2.4.dp.toPx()
                    val pivotOuterR = 6.dp.toPx()
                    val pivotInnerR = 2.2.dp.toPx()

                    val left = 12.dp.toPx()
                    val right = w - 12.dp.toPx()
                    val barSpan = right - left
                    val trackY = size.height - 20.dp.toPx()
                    val barStrokeW = 5.dp.toPx()
                    val markerHalfH = 7.dp.toPx()
                    val markerStrokeW = 1.6.dp.toPx()
                    val markerR = 5.dp.toPx()

                    val thresh200X = left + barSpan * (BatshieldConstants.GAS_ELEVATED_LEVEL / BatshieldConstants.GAS_DIAL_MAX.toFloat())
                    val thresh400X = left + barSpan * (BatshieldConstants.GAS_WARN_LEVEL / BatshieldConstants.GAS_DIAL_MAX.toFloat())
                    val scaleLabelPositions = scaleLabelLayouts.map { (v, layout) ->
                        val x = left + barSpan * (v / BatshieldConstants.GAS_DIAL_MAX.toFloat())
                        val drawX = when (v) {
                            0 -> x
                            1000 -> x - layout.size.width
                            else -> x - layout.size.width / 2f
                        }
                        Offset(drawX, trackY + 7.dp.toPx()) to layout
                    }

                    val valueTopLeft = Offset(cx - valueLayout.size.width / 2f, cy + radius * 0.48f)
                    val stateTopLeft = Offset(
                        cx - stateLayout.size.width / 2f,
                        valueTopLeft.y + valueLayout.size.height + 1.dp.toPx()
                    )

                    val innerHighlightColor = accentColor.copy(alpha = 0.7f)
                    val haloOuterR = radius + 17.dp.toPx()
                    val haloDashR = radius + 12.dp.toPx()
                    val pulseBaseR = radius + 16.dp.toPx()
                    val pulseAmpR = 3.dp.toPx()

                    onDrawBehind {
                        val animatedFrac = animatedFracState.value
                        val pulse = if (isAlert) 0.5f + 0.5f * sin(pulsePhaseState.value) else 0f

                        val haloColor = if (isAlert || animatedFrac > 0.04f) accentColor else Border
                        drawCircle(color = HaloOuterColor, radius = haloOuterR, center = center, style = haloOuterStroke)
                        drawCircle(color = haloColor, radius = haloDashR, center = center, style = haloDashStroke)
                        if (isAlert) {
                            drawCircle(
                                color = accentColor.copy(alpha = 0.4f + 0.45f * pulse),
                                radius = pulseBaseR + pulseAmpR * pulse,
                                center = center,
                                style = alertPulseStroke
                            )
                        }

                        drawArc(
                            color = ArcTrack,
                            startAngle = 135f,
                            sweepAngle = 270f,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = arcStroke
                        )

                        if (animatedFrac > 0.002f) {
                            val sweep = 270f * animatedFrac
                            drawArc(
                                color = accentColor,
                                startAngle = 135f,
                                sweepAngle = sweep,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = arcStroke
                            )
                            drawArc(
                                color = innerHighlightColor,
                                startAngle = 135f,
                                sweepAngle = sweep,
                                useCenter = false,
                                topLeft = innerTopLeft,
                                size = innerSize,
                                style = innerArcStroke
                            )
                        }

                        val activeThreshold = animatedFrac + 0.001f
                        for (tick in 0..50) {
                            val major = tick % 5 == 0
                            drawLine(
                                color = if (tick / 50f <= activeThreshold) accentColor else TickInactive,
                                start = tickStarts[tick],
                                end = tickEnds[tick],
                                strokeWidth = if (major) majorTickWidth else minorTickWidth,
                                cap = StrokeCap.Round
                            )
                        }

                        for ((pos, layout) in dialLabelPositions) {
                            drawText(layout, topLeft = pos)
                        }

                        val needleRad = Math.toRadians(225.0 - 270.0 * animatedFrac)
                        val tip = Offset(
                            cx + needleR * cos(needleRad).toFloat(),
                            cy - needleR * sin(needleRad).toFloat()
                        )
                        drawLine(
                            color = NeedleShadowColor,
                            start = center + needleShadowOffset,
                            end = tip + needleShadowOffset,
                            strokeWidth = needleShadowW,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = NeedleColor,
                            start = center,
                            end = tip,
                            strokeWidth = needleW,
                            cap = StrokeCap.Round
                        )
                        drawCircle(color = accentColor, radius = pivotOuterR, center = center)
                        drawCircle(color = PivotRimColor, radius = pivotOuterR, center = center, style = rimStroke)
                        drawCircle(color = NeedleColor, radius = pivotInnerR, center = center)

                        drawText(valueLayout, topLeft = valueTopLeft)
                        drawText(stateLayout, topLeft = stateTopLeft)

                        drawLine(
                            color = ScaleTrackColor,
                            start = Offset(left, trackY),
                            end = Offset(right, trackY),
                            strokeWidth = barStrokeW,
                            cap = StrokeCap.Round
                        )
                        val markerX = left + barSpan * animatedFrac
                        if (animatedFrac > 0.001f) {
                            drawLine(
                                color = accentColor,
                                start = Offset(left, trackY),
                                end = Offset(markerX, trackY),
                                strokeWidth = barStrokeW,
                                cap = StrokeCap.Round
                            )
                        }
                        drawLine(
                            color = Amber,
                            start = Offset(thresh200X, trackY - markerHalfH),
                            end = Offset(thresh200X, trackY + markerHalfH),
                            strokeWidth = markerStrokeW
                        )
                        drawLine(
                            color = Red,
                            start = Offset(thresh400X, trackY - markerHalfH),
                            end = Offset(thresh400X, trackY + markerHalfH),
                            strokeWidth = markerStrokeW
                        )
                        val markerCenter = Offset(markerX, trackY)
                        drawCircle(color = accentColor, radius = markerR, center = markerCenter)
                        drawCircle(color = PivotRimColor, radius = markerR, center = markerCenter, style = rimStroke)

                        for ((pos, layout) in scaleLabelPositions) {
                            drawText(layout, topLeft = pos)
                        }
                    }
                }
        )

        Text(
            text = rawText,
            color = Muted,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 10.sp,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.mq2_footnote),
            color = Subtle,
            fontFamily = InterFontFamily,
            fontSize = 8.5.sp,
            letterSpacing = 0.3.sp,
            textAlign = TextAlign.Center
        )
    }
}
