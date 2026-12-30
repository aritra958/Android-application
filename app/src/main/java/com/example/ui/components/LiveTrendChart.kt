package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.HistorySample
import com.example.ui.theme.Amber
import com.example.ui.theme.Border
import com.example.ui.theme.ChartBg
import com.example.ui.theme.Cyan
import com.example.ui.theme.Gold
import com.example.ui.theme.Green
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.Muted
import com.example.ui.theme.Panel
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.ui.theme.TextPrimary

private val GridLineColor = Color(0xFF162033)

/**
 * Live trend chart plotting the last 90 telemetry samples across 4 normalized channels:
 * Temp (Cyan /60°C), Voltage (Green /16V), Current (Gold /0.25A), Gas (Amber /1000 ADC).
 * Uses drawWithCache to reuse Path/Stroke/PathEffect allocations across frames.
 */
@Composable
fun LiveTrendChartCard(
    history: List<HistorySample>,
    modifier: Modifier = Modifier
) {
    val chartCd = stringResource(R.string.cd_trend_chart)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Panel)
            .border(1.dp, Border, RoundedCornerShape(10.dp))
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "GRAPHS — LIVE TREND",
                color = TextPrimary,
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                letterSpacing = 0.5.sp
            )
            Text(
                text = "${history.size}/90 pts",
                color = Muted,
                fontFamily = InterFontFamily,
                fontSize = 10.sp
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LegendDot("Temp", Cyan)
            LegendDot("Voltage", Green)
            LegendDot("Current", Gold)
            LegendDot("Gas", Amber)
        }

        Spacer(modifier = Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(190.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(ChartBg)
                .border(1.dp, Border, RoundedCornerShape(6.dp))
                .semantics { contentDescription = chartCd },
            contentAlignment = Alignment.Center
        ) {
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val w = size.width
                        val h = size.height
                        val padX = 10.dp.toPx()
                        val padY = 12.dp.toPx()
                        val gridStroke = 1.dp.toPx()
                        val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 8f))
                        val seriesStroke = Stroke(
                            width = 2.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                        val gridYs = floatArrayOf(h * 0.25f, h * 0.5f, h * 0.75f)
                        val reusablePath = Path()

                        onDrawBehind {
                            for (y in gridYs) {
                                drawLine(
                                    color = GridLineColor,
                                    start = Offset(padX, y),
                                    end = Offset(w - padX, y),
                                    strokeWidth = gridStroke,
                                    pathEffect = dash
                                )
                            }

                            val count = history.size
                            if (count >= 2) {
                                val usableW = w - padX * 2f
                                val usableH = h - padY * 2f
                                val denom = (count - 1).toFloat()

                                fun plotSeries(
                                    color: Color,
                                    maxVal: Double,
                                    selector: (HistorySample) -> Double
                                ) {
                                    reusablePath.reset()
                                    for (idx in 0 until count) {
                                        val x = padX + (idx / denom) * usableW
                                        val norm = (selector(history[idx]) / maxVal)
                                            .coerceIn(0.0, 1.0)
                                            .toFloat()
                                        val y = (h - padY) - norm * usableH
                                        if (idx == 0) reusablePath.moveTo(x, y) else reusablePath.lineTo(x, y)
                                    }
                                    drawPath(path = reusablePath, color = color, style = seriesStroke)
                                }

                                plotSeries(Cyan, 60.0) { it.tempC }
                                plotSeries(Green, 16.0) { it.voltageV }
                                plotSeries(Gold, 0.25) { it.currentA }
                                plotSeries(Amber, 1000.0) { it.mq2Raw.toDouble() }
                            }
                        }
                    }
            )

            if (history.size < 2) {
                Text(
                    text = stringResource(R.string.empty_chart_hint),
                    color = Muted,
                    fontFamily = InterFontFamily,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            color = Muted,
            fontFamily = InterFontFamily,
            fontSize = 10.sp
        )
    }
}
