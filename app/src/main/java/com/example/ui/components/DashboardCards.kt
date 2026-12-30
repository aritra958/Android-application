package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.ExposureZero
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.BatshieldConstants
import com.example.data.BatshieldUiState
import com.example.data.ConnectionState
import com.example.data.StatusTone
import com.example.data.formatDuration
import com.example.data.formatPeakTemp
import com.example.data.formatVoltageRange
import com.example.ui.theme.AlertAmberBg
import com.example.ui.theme.AlertRedBg
import com.example.ui.theme.Amber
import com.example.ui.theme.Blue
import com.example.ui.theme.Border
import com.example.ui.theme.ButtonAltBg
import com.example.ui.theme.ButtonBg
import com.example.ui.theme.Card
import com.example.ui.theme.CardAlt
import com.example.ui.theme.ChartBg
import com.example.ui.theme.Cyan
import com.example.ui.theme.Gold
import com.example.ui.theme.Green
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LedOff
import com.example.ui.theme.Muted
import com.example.ui.theme.Panel
import com.example.ui.theme.Red
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.ui.theme.Subtle
import com.example.ui.theme.TextPrimary

fun StatusTone.toColor(): Color = when (this) {
    StatusTone.NORMAL -> Green
    StatusTone.WARNING -> Amber
    StatusTone.CRITICAL -> Red
    StatusTone.INFO -> Cyan
    StatusTone.MUTED -> Muted
}

fun gasStateColor(state: String): Color = when (state) {
    "CLEAN" -> Green
    "ELEVATED" -> Amber
    "ALERT", "SATURATED" -> Red
    "WARMING" -> Cyan
    else -> Muted
}

@Composable
fun TopConsoleBar(
    activeProfileName: String,
    connectionState: ConnectionState,
    onOpenDrawer: () -> Unit,
    onOpenProfiles: () -> Unit,
    onOpenConnection: () -> Unit,
    onOpenSnapshot: () -> Unit,
    onSaveReport: () -> Unit,
    onToggleDemo: () -> Unit,
    onZero: () -> Unit,
    modifier: Modifier = Modifier
) {
    val connColor = when (connectionState) {
        is ConnectionState.UsbConnected, is ConnectionState.WifiConnected -> Green
        is ConnectionState.Simulated, is ConnectionState.Connecting -> Cyan
        is ConnectionState.Error -> Red
        is ConnectionState.Disconnected -> Muted
    }
    val isSimActive = connectionState is ConnectionState.Simulated

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Panel)
            .border(1.dp, Border, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        // Brand row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenDrawer)
                    .padding(vertical = 2.dp, horizontal = 2.dp)
                    .testTag("brand_drawer_button"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ShieldLogo(size = 44.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = stringResource(R.string.brand_title),
                        color = TextPrimary,
                        fontFamily = SpaceGroteskFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.brand_subtitle),
                        color = Cyan,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 8.sp,
                        letterSpacing = 0.6.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(
                onClick = onOpenDrawer,
                modifier = Modifier.testTag("reports_drawer_icon_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.FolderOpen,
                    contentDescription = stringResource(R.string.action_reports),
                    tint = Cyan,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Scrollable action chips bar (always >= 48.dp touch target)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ConsoleActionButton(
                text = activeProfileName,
                icon = Icons.Rounded.Tune,
                fg = Gold,
                bg = ButtonAltBg,
                onClick = onOpenProfiles,
                testTag = "battery_profile_button"
            )
            ConsoleActionButton(
                text = "LINK: ${connectionState.shortTag}",
                icon = Icons.Rounded.Link,
                fg = connColor,
                bg = ButtonAltBg,
                borderColor = if (connectionState.isHardwareConnected || isSimActive) connColor.copy(alpha = 0.55f) else Border,
                onClick = onOpenConnection,
                testTag = "connection_button"
            )
            ConsoleActionButton(
                text = "SNAPSHOT",
                icon = Icons.Rounded.CameraAlt,
                fg = Cyan,
                onClick = onOpenSnapshot,
                testTag = "snapshot_button"
            )
            ConsoleActionButton(
                text = "SAVE",
                icon = Icons.Rounded.Save,
                fg = Green,
                onClick = onSaveReport,
                testTag = "save_report_button"
            )
            ConsoleActionButton(
                text = if (isSimActive) "STOP DEMO" else "DEMO",
                icon = if (isSimActive) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                fg = if (isSimActive) Red else TextPrimary,
                borderColor = if (isSimActive) Red.copy(alpha = 0.5f) else Border,
                onClick = onToggleDemo,
                testTag = "demo_toggle_button"
            )
            ConsoleActionButton(
                text = "ZERO (Z)",
                icon = Icons.Rounded.ExposureZero,
                fg = Gold,
                onClick = onZero,
                testTag = "zero_button"
            )
        }
    }
}

@Composable
fun ConsoleActionButton(
    text: String,
    fg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    bg: Color = ButtonBg,
    borderColor: Color = Border,
    testTag: String? = null
) {
    val taggedModifier = if (testTag != null) modifier.testTag(testTag) else modifier
    Row(
        modifier = taggedModifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
        }
        Text(
            text = text,
            color = fg,
            fontFamily = SpaceGroteskFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            letterSpacing = 0.4.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FaultBannerCard(
    state: BatshieldUiState,
    modifier: Modifier = Modifier
) {
    val hasFaults = state.activeFaultMessages.isNotEmpty()
    val bannerFg = if (hasFaults) state.faultBannerTone.toColor() else Green
    val bannerBgState = animateColorAsState(
        targetValue = when {
            !hasFaults -> Panel
            state.faultBannerTone == StatusTone.CRITICAL -> AlertRedBg
            else -> AlertAmberBg
        },
        animationSpec = tween(250),
        label = "fault_banner_bg"
    )
    val bannerText = if (hasFaults) {
        "⚠  ACTIVE FAULTS  ·  " + state.activeFaultMessages.joinToString("  ·  ")
    } else {
        "◉  " + stringResource(R.string.status_all_normal)
    }

    val isCharging = state.latest.mode == "CHARGING"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Panel)
            .border(
                width = 1.dp,
                color = if (hasFaults) bannerFg.copy(alpha = 0.65f) else Border,
                shape = RoundedCornerShape(10.dp)
            )
            .padding(10.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .drawBehind { drawRect(bannerBgState.value) }
                .padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            Text(
                text = bannerText,
                color = bannerFg,
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                letterSpacing = 0.3.sp
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 5 hardware mirror LEDs
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            LedIndicator("CUT-OFF", "relay / current", Red, state.ledStates.cutOff)
            LedIndicator("GAS / FAULT", "sensor alert", Red, state.ledStates.gasOrFault)
            LedIndicator("THERMAL", "temperature", Amber, state.ledStates.thermal)
            LedIndicator("VOLTAGE", "battery", Amber, state.ledStates.voltage)
            LedIndicator("CASE FORCE", "FSR 402", Blue, state.ledStates.caseForce)
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 5 status pills
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StatusPill(
                text = "MODE: ${state.latest.mode}",
                color = if (isCharging) Cyan else TextPrimary
            )
            StatusPill(
                text = "RELAY: ${if (state.latest.relayOn) "ON" else "OFF"}",
                color = if (state.latest.relayOn) Green else Muted
            )
            StatusPill(
                text = "CHARGING ${formatDuration(state.chargeSeconds)}",
                color = TextPrimary
            )
            StatusPill(
                text = "FLAGS ${state.activeTriggers}/${BatshieldConstants.BUZZER_MIN_TRIGGERS}",
                color = when {
                    state.activeTriggers == 0 -> Muted
                    state.activeTriggers < BatshieldConstants.BUZZER_MIN_TRIGGERS -> Amber
                    else -> Red
                }
            )
            StatusPill(
                text = if (state.buzzerWouldSound) "BUZZER SOUNDING" else "BUZZER SILENT",
                color = if (state.buzzerWouldSound) Red else Muted
            )
        }
    }
}

@Composable
private fun LedIndicator(
    label: String,
    hint: String,
    activeColor: Color,
    active: Boolean
) {
    val dotColorState = animateColorAsState(
        targetValue = if (active) activeColor else LedOff,
        animationSpec = tween(200),
        label = "led_$label"
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .drawBehind { drawCircle(dotColorState.value) }
                .border(
                    width = if (active) 1.dp else 0.dp,
                    color = if (active) Color.White.copy(alpha = 0.6f) else Color.Transparent,
                    shape = CircleShape
                )
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            color = if (active) TextPrimary else Muted,
            fontFamily = SpaceGroteskFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 9.5.sp
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = hint,
            color = Subtle,
            fontFamily = InterFontFamily,
            fontSize = 8.5.sp
        )
    }
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(CardAlt)
            .border(1.dp, Border, RoundedCornerShape(5.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            color = color,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 9.5.sp
        )
    }
}

@Composable
fun VoltageBannerCard(
    state: BatshieldUiState,
    modifier: Modifier = Modifier
) {
    val p = state.activeProfile
    val v = state.latest.voltageV
    val hasSignal = v > 0.1
    val voltColor = when {
        !hasSignal -> Muted
        v < p.low -> Amber
        v > p.overcharge -> Red
        else -> Green
    }
    val voltLabel = when {
        !hasSignal -> "NO SIGNAL"
        v < p.low -> "LOW VOLTAGE"
        v > p.overcharge -> "OVERCHARGE"
        v >= p.full -> "FULL"
        else -> "NOMINAL"
    }
    val fraction = if (hasSignal) {
        ((v - p.critical) / (p.overcharge - p.critical).coerceAtLeast(0.1)).toFloat()
    } else 0f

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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.BatteryChargingFull,
                    contentDescription = null,
                    tint = Gold,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = "BATTERY VOLTAGE  ·  ${p.name}",
                    color = Muted,
                    fontFamily = SpaceGroteskFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    letterSpacing = 0.4.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = voltLabel,
                color = voltColor,
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Text(
                text = if (hasSignal) "%.2f V".format(v) else "--.-- V",
                color = if (hasSignal) TextPrimary else Muted,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 26.sp
            )
            Text(
                text = "low <%.2fV  ·  over >%.2fV".format(p.low, p.overcharge),
                color = Muted,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 10.sp,
                modifier = Modifier.padding(bottom = 3.dp)
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
        BarGauge(fraction = fraction, color = voltColor, height = 12.dp)
    }
}

@Composable
fun SensorCard(
    title: String,
    valueText: String,
    subtitle: String,
    fraction: Float,
    accentColor: Color,
    valueColor: Color = TextPrimary,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Card)
            .border(1.dp, Border, RoundedCornerShape(10.dp))
            .padding(11.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = Muted,
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 9.5.sp,
                letterSpacing = 0.4.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(accentColor)
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = valueText,
            color = valueColor,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            maxLines = 1
        )

        Spacer(modifier = Modifier.height(6.dp))
        BarGauge(fraction = fraction, color = accentColor, height = 6.dp)
        Spacer(modifier = Modifier.height(5.dp))

        Text(
            text = subtitle,
            color = Muted,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 9.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun GasSensorPanelCard(
    state: BatshieldUiState,
    modifier: Modifier = Modifier
) {
    val gState = state.latest.mq2State
    val gColor = gasStateColor(gState)
    val isAlert = state.latest.mq2Alert || gState == "SATURATED"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Card)
            .border(
                width = 1.dp,
                color = if (isAlert) Red.copy(alpha = 0.7f) else Border,
                shape = RoundedCornerShape(10.dp)
            )
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "MQ-2 GAS SENSOR RESPONSE",
                color = Cyan,
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                letterSpacing = 0.4.sp
            )
            Text(
                text = "FW AVG ${state.latest.mq2Raw}",
                color = gColor,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        GasDialGauge(
            mq2Filtered = state.latest.mq2Raw,
            mq2Raw = state.latest.mq2RawRaw,
            gasState = gState,
            accentColor = gColor,
            isAlert = isAlert
        )
    }
}

@Composable
fun ConditionSummaryCard(
    state: BatshieldUiState,
    modifier: Modifier = Modifier
) {
    val scoreColor = state.condition.tone.toColor()
    val ratingColor = state.rating.tone.toColor()
    val barCd = stringResource(R.string.cd_condition_bar)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Panel)
            .border(1.5.dp, Border, RoundedCornerShape(10.dp))
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "BATTERY CONDITION SUMMARY",
                color = Gold,
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 11.5.sp,
                letterSpacing = 0.4.sp,
                modifier = Modifier.weight(1f)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = state.rating.label,
                    color = ratingColor,
                    fontFamily = SpaceGroteskFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "${state.condition.score}%",
                    color = scoreColor,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = state.condition.statusLabel,
            color = scoreColor,
            fontFamily = SpaceGroteskFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp
        )

        Spacer(modifier = Modifier.height(6.dp))

        // Condition score bar
        val scoreFraction = (state.condition.score / 100f).coerceIn(0f, 1f)
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .semantics { contentDescription = "$barCd: ${state.condition.score}%" }
                .drawWithCache {
                    val w = size.width
                    val h = size.height
                    val outerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                    val innerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                    val borderStroke = Stroke(width = 1.5.dp.toPx())
                    val pad = 4.dp.toPx()
                    val fullSize = Size(w, h)
                    val innerTopLeft = Offset(pad, pad)
                    val innerHeight = h - pad * 2f
                    val fillW = (w - pad * 2f) * scoreFraction

                    onDrawBehind {
                        drawRoundRect(
                            color = ChartBg,
                            topLeft = Offset.Zero,
                            size = fullSize,
                            cornerRadius = outerRadius
                        )
                        drawRoundRect(
                            color = Border,
                            topLeft = Offset.Zero,
                            size = fullSize,
                            cornerRadius = outerRadius,
                            style = borderStroke
                        )
                        if (fillW > 2f) {
                            drawRoundRect(
                                color = scoreColor,
                                topLeft = innerTopLeft,
                                size = Size(fillW, innerHeight),
                                cornerRadius = innerRadius
                            )
                        }
                    }
                }
        )

        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = state.condition.factorsText,
            color = Muted,
            fontFamily = InterFontFamily,
            fontSize = 10.sp
        )

        Spacer(modifier = Modifier.height(10.dp))

        // 3x2 summary KV grid
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SummaryKvTile("Peak Temp", formatPeakTemp(state.peakTemp), Modifier.weight(1f))
            SummaryKvTile("Peak Current", "%.3f A".format(state.peakCurrent), Modifier.weight(1f))
            SummaryKvTile("Voltage Range", formatVoltageRange(state.minVolt, state.maxVolt), Modifier.weight(1f))
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SummaryKvTile(
                "Alert / Cutoff",
                "${state.warningEvents} / ${state.cutoffEvents}",
                Modifier.weight(1f)
            )
            SummaryKvTile("Buzzer Fires", "${state.buzzerFireCount}", Modifier.weight(1f))
            SummaryKvTile("Charge Time", formatDuration(state.chargeSeconds), Modifier.weight(1f))
        }
    }
}

@Composable
private fun SummaryKvTile(
    title: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(7.dp))
            .background(Card)
            .border(1.dp, Border, RoundedCornerShape(7.dp))
            .padding(horizontal = 8.dp, vertical = 7.dp)
    ) {
        Text(
            text = title.uppercase(),
            color = Muted,
            fontFamily = SpaceGroteskFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 8.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            color = TextPrimary,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
