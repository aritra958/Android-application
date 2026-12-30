package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.BatshieldUiState
import com.example.data.BatteryProfile
import com.example.data.ConnectionState
import com.example.data.DiagnosticRow
import com.example.data.ProfileValidationResult
import com.example.data.SavedReport
import com.example.data.SnapshotFlag
import com.example.data.validateBatteryProfile
import com.example.ui.theme.Amber
import com.example.ui.theme.Blue
import com.example.ui.theme.Border
import com.example.ui.theme.ButtonBg
import com.example.ui.theme.Card
import com.example.ui.theme.CardAlt
import com.example.ui.theme.Cyan
import com.example.ui.theme.Gold
import com.example.ui.theme.Green
import com.example.ui.theme.InputBg
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.Muted
import com.example.ui.theme.Panel
import com.example.ui.theme.Red
import com.example.ui.theme.SelectedRowBg
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.ui.theme.TextPrimary

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SavedReportsDrawerContent(
    reports: List<SavedReport>,
    selectedIds: Set<String>,
    onClose: () -> Unit,
    onSaveSession: () -> Unit,
    onExportCsv: () -> Unit,
    onExportJson: () -> Unit,
    onDeleteSelected: () -> Unit,
    onToggleSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(340.dp)
            .background(CardAlt)
            .border(width = 1.5.dp, color = Cyan)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Panel)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "SESSION REPORTS & DATA",
                color = Cyan,
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onClose,
                modifier = Modifier.testTag("close_drawer_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.cd_close_drawer),
                    tint = TextPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        // Action strip
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ConsoleActionButton(
                text = "SAVE",
                icon = Icons.Rounded.Save,
                fg = Green,
                onClick = onSaveSession,
                testTag = "drawer_save_button"
            )
            ConsoleActionButton(
                text = "CSV",
                icon = Icons.Rounded.Download,
                fg = TextPrimary,
                onClick = onExportCsv,
                testTag = "drawer_export_csv_button"
            )
            ConsoleActionButton(
                text = "JSON",
                icon = Icons.Rounded.Download,
                fg = TextPrimary,
                onClick = onExportJson,
                testTag = "drawer_export_json_button"
            )
            ConsoleActionButton(
                text = "DELETE (${selectedIds.size})",
                icon = Icons.Rounded.Delete,
                fg = Red,
                borderColor = if (selectedIds.isNotEmpty()) Red.copy(alpha = 0.6f) else Border,
                onClick = onDeleteSelected,
                testTag = "drawer_delete_button"
            )
        }

        // Table header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Panel)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Spacer(modifier = Modifier.width(34.dp))
            Text("SAVED", color = Cyan, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.6f))
            Text("TYPE", color = Cyan, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(0.9f), textAlign = TextAlign.Center)
            Text("PEAK", color = Cyan, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.0f), textAlign = TextAlign.Center)
            Text("HEALTH", color = Cyan, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.0f), textAlign = TextAlign.End)
        }
        HorizontalDivider(color = Border, thickness = 1.dp)

        if (reports.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = Muted.copy(alpha = 0.6f),
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.empty_reports_title),
                        color = TextPrimary,
                        fontFamily = SpaceGroteskFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.empty_reports_hint),
                        color = Muted,
                        fontFamily = InterFontFamily,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                items(
                    items = reports,
                    key = { it.id },
                    contentType = { "report_row" }
                ) { report ->
                    val isSelected = report.id in selectedIds
                    val ratingColor = when (report.rating) {
                        "DEGRADED" -> Red
                        "WATCH" -> Amber
                        else -> Green
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isSelected) SelectedRowBg else Color.Transparent)
                            .clickable { onToggleSelect(report.id) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = isSelected,
                            onCheckedChange = { onToggleSelect(report.id) },
                            colors = CheckboxDefaults.colors(
                                checkedColor = Cyan,
                                uncheckedColor = Muted,
                                checkmarkColor = CardAlt
                            )
                        )
                        Column(modifier = Modifier.weight(1.6f)) {
                            Text(
                                text = report.savedAt.take(10),
                                color = TextPrimary,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = report.savedAt.drop(11),
                                color = Muted,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 9.sp
                            )
                        }
                        Text(
                            text = report.type,
                            color = if (report.type == "AUTO") Cyan else Muted,
                            fontFamily = SpaceGroteskFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(0.9f)
                        )
                        Column(
                            modifier = Modifier.weight(1.0f),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "${report.peakTemp}°C",
                                color = TextPrimary,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 9.5.sp
                            )
                            Text(
                                text = "${report.peakCurr}A",
                                color = Gold,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 9.sp
                            )
                        }
                        Text(
                            text = report.rating,
                            color = ratingColor,
                            fontFamily = SpaceGroteskFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.5.sp,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(1.0f)
                        )
                    }
                    HorizontalDivider(color = Border.copy(alpha = 0.45f), thickness = 0.5.dp)
                }
            }
        }
    }
}

@Composable
private fun BatshieldDialogShell(
    title: String,
    subtitle: String? = null,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 680.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Panel)
                .border(1.5.dp, Border, RoundedCornerShape(14.dp))
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        color = Cyan,
                        fontFamily = SpaceGroteskFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        letterSpacing = 0.5.sp
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = subtitle,
                            color = Muted,
                            fontFamily = InterFontFamily,
                            fontSize = 11.sp
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = Muted
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
fun BatteryProfileManagerDialog(
    profiles: List<BatteryProfile>,
    activeIndex: Int,
    onSelect: (Int) -> Unit,
    onEdit: (Int) -> Unit,
    onAdd: () -> Unit,
    onDismiss: () -> Unit
) {
    BatshieldDialogShell(
        title = "BATTERY PROFILE MANAGER",
        subtitle = "Select a profile or edit its voltage thresholds.",
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            profiles.forEachIndexed { idx, profile ->
                val active = idx == activeIndex
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Card)
                        .border(1.dp, if (active) Green else Border, RoundedCornerShape(10.dp))
                        .padding(11.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (active) "${profile.name}  • ACTIVE" else profile.name,
                            color = if (active) Green else TextPrimary,
                            fontFamily = SpaceGroteskFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                        if (active) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Active profile",
                                tint = Green,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Full %.2fV · Nom %.2fV · Low %.2fV · Crit %.2fV · Over %.2fV · %d cell(s)"
                            .format(profile.full, profile.nominal, profile.low, profile.critical, profile.overcharge, profile.cells),
                        color = Muted,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ConsoleActionButton(
                            text = "EDIT",
                            icon = Icons.Rounded.Edit,
                            fg = Gold,
                            onClick = { onEdit(idx) },
                            testTag = "profile_edit_$idx"
                        )
                        ConsoleActionButton(
                            text = if (active) "IN USE" else "USE",
                            fg = if (active) Green else Cyan,
                            borderColor = if (active) Green.copy(alpha = 0.5f) else Border,
                            onClick = { onSelect(idx) },
                            testTag = "profile_use_$idx"
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            ConsoleActionButton(
                text = "ADD PROFILE",
                icon = Icons.Rounded.Add,
                fg = Green,
                onClick = onAdd,
                testTag = "add_profile_button"
            )
            ConsoleActionButton(
                text = "CLOSE",
                fg = TextPrimary,
                onClick = onDismiss
            )
        }
    }
}

@Composable
fun BatteryProfileEditorDialog(
    initial: BatteryProfile,
    isNew: Boolean,
    onSave: (BatteryProfile) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initial.name) }
    var full by remember { mutableStateOf("%.2f".format(initial.full)) }
    var nominal by remember { mutableStateOf("%.2f".format(initial.nominal)) }
    var low by remember { mutableStateOf("%.2f".format(initial.low)) }
    var critical by remember { mutableStateOf("%.2f".format(initial.critical)) }
    var overcharge by remember { mutableStateOf("%.2f".format(initial.overcharge)) }
    var cells by remember { mutableStateOf(initial.cells.toString()) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    BatshieldDialogShell(
        title = if (isNew) "ADD BATTERY PROFILE" else "EDIT BATTERY PROFILE",
        subtitle = "Required order: Critical < Low ≤ Nominal ≤ Full < Overcharge.",
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ProfileField("Profile name", name, { name = it }, numeric = false)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ProfileField("Full (V)", full, { full = it }, Modifier.weight(1f))
                ProfileField("Nominal (V)", nominal, { nominal = it }, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ProfileField("Low (V)", low, { low = it }, Modifier.weight(1f))
                ProfileField("Critical (V)", critical, { critical = it }, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ProfileField("Overcharge (V)", overcharge, { overcharge = it }, Modifier.weight(1f))
                ProfileField("Cells (1–24)", cells, { cells = it }, Modifier.weight(1f))
            }

            if (errorMsg != null) {
                Text(
                    text = errorMsg!!,
                    color = Red,
                    fontFamily = InterFontFamily,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            ConsoleActionButton(text = "CANCEL", fg = TextPrimary, onClick = onDismiss)
            Spacer(modifier = Modifier.width(8.dp))
            ConsoleActionButton(
                text = "SAVE PROFILE",
                icon = Icons.Rounded.Save,
                fg = Green,
                onClick = {
                    when (val res = validateBatteryProfile(name, full, nominal, low, critical, overcharge, cells)) {
                        is ProfileValidationResult.Valid -> {
                            errorMsg = null
                            onSave(res.profile)
                        }
                        is ProfileValidationResult.Invalid -> {
                            errorMsg = res.message
                        }
                    }
                },
                testTag = "save_profile_confirm_button"
            )
        }
    }
}

@Composable
private fun ProfileField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    numeric: Boolean = true
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, fontSize = 11.sp) },
        singleLine = true,
        keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Cyan,
            unfocusedBorderColor = Border,
            focusedLabelColor = Cyan,
            unfocusedLabelColor = Muted,
            focusedTextColor = TextPrimary,
            unfocusedTextColor = TextPrimary,
            focusedContainerColor = InputBg,
            unfocusedContainerColor = InputBg
        ),
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
fun ConnectionDialog(
    state: BatshieldUiState,
    onRefreshUsb: () -> Unit,
    onSelectUsbDevice: (Int) -> Unit,
    onToggleUsb: () -> Unit,
    onWifiIpChange: (String) -> Unit,
    onWifiPortChange: (String) -> Unit,
    onToggleWifi: () -> Unit,
    onZero: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onDismiss: () -> Unit
) {
    var usbMenuExpanded by remember { mutableStateOf(false) }
    val selectedUsb = state.usbDevices.firstOrNull { it.deviceId == state.selectedUsbDeviceId }
        ?: state.usbDevices.firstOrNull()
    val usbConnected = state.connectionState is ConnectionState.UsbConnected
    val wifiConnected = state.connectionState is ConnectionState.WifiConnected
    val statusColor = when (state.connectionState) {
        is ConnectionState.UsbConnected, is ConnectionState.WifiConnected -> Green
        is ConnectionState.Error -> Red
        else -> Cyan
    }

    BatshieldDialogShell(
        title = "DEVICE CONNECTION",
        subtitle = state.connectionState.detailText,
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Current status banner
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Card)
                    .border(1.dp, statusColor.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                    .padding(10.dp)
            ) {
                Text(
                    text = "LINK: ${state.connectionState.detailText}",
                    color = statusColor,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
            }

            // USB-C OTG Serial panel
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Card)
                    .border(1.dp, Border, RoundedCornerShape(10.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Usb, contentDescription = null, tint = Cyan, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "USB-C OTG SERIAL (115200 BAUD)",
                        color = TextPrimary,
                        fontFamily = SpaceGroteskFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }

                Box(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(7.dp))
                            .background(InputBg)
                            .border(1.dp, Border, RoundedCornerShape(7.dp))
                            .clickable(enabled = state.usbDevices.isNotEmpty()) { usbMenuExpanded = true }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = selectedUsb?.label ?: "No USB serial device detected",
                            color = if (selectedUsb != null) TextPrimary else Muted,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    DropdownMenu(
                        expanded = usbMenuExpanded,
                        onDismissRequest = { usbMenuExpanded = false }
                    ) {
                        state.usbDevices.forEach { dev ->
                            DropdownMenuItem(
                                text = { Text(dev.label, fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp) },
                                onClick = {
                                    onSelectUsbDevice(dev.deviceId)
                                    usbMenuExpanded = false
                                }
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ConsoleActionButton(
                        text = "REFRESH",
                        icon = Icons.Rounded.Refresh,
                        fg = TextPrimary,
                        onClick = onRefreshUsb,
                        testTag = "usb_refresh_button"
                    )
                    ConsoleActionButton(
                        text = if (usbConnected) "DISCONNECT USB" else "CONNECT USB-C",
                        icon = Icons.Rounded.Usb,
                        fg = if (usbConnected) Red else Cyan,
                        onClick = onToggleUsb,
                        modifier = Modifier.weight(1f),
                        testTag = "usb_connect_button"
                    )
                }
            }

            // Wi-Fi TCP panel
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Card)
                    .border(1.dp, Border, RoundedCornerShape(10.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Wifi, contentDescription = null, tint = Cyan, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "WI-FI TCP CLIENT (JSON LINES)",
                        color = TextPrimary,
                        fontFamily = SpaceGroteskFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProfileField("Host / IP", state.wifiIp, onWifiIpChange, Modifier.weight(2f), numeric = false)
                    ProfileField("Port", state.wifiPort, onWifiPortChange, Modifier.weight(1f))
                }
                ConsoleActionButton(
                    text = if (wifiConnected) "DISCONNECT WI-FI" else "CONNECT WI-FI",
                    icon = Icons.Rounded.Wifi,
                    fg = if (wifiConnected) Red else Cyan,
                    onClick = onToggleWifi,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "wifi_connect_button"
                )
            }

            // Actions footer
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ConsoleActionButton(
                    text = "RE-ZERO (Z)",
                    fg = Gold,
                    onClick = onZero,
                    testTag = "modal_zero_button"
                )
                ConsoleActionButton(
                    text = "DIAGNOSTICS",
                    icon = Icons.Rounded.HealthAndSafety,
                    fg = Blue,
                    onClick = onOpenDiagnostics,
                    testTag = "open_diagnostics_button"
                )
            }
        }
    }
}

@Composable
fun DiagnosticsDialog(
    rows: List<DiagnosticRow>,
    onDismiss: () -> Unit
) {
    BatshieldDialogShell(
        title = "DIAGNOSTIC SUMMARY",
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            rows.forEach { row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(7.dp))
                        .background(Card)
                        .border(1.dp, Border, RoundedCornerShape(7.dp))
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = row.key,
                        color = Muted,
                        fontFamily = SpaceGroteskFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        modifier = Modifier.weight(0.9f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = row.value,
                        color = row.tone.toColor(),
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1.3f)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.diag_disclaimer),
            color = Muted,
            fontFamily = InterFontFamily,
            fontSize = 10.sp
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            ConsoleActionButton(text = "CLOSE", fg = TextPrimary, onClick = onDismiss)
        }
    }
}

@Composable
fun SnapshotDialog(
    state: BatshieldUiState,
    flags: List<SnapshotFlag>,
    onDismiss: () -> Unit
) {
    val d = state.latest
    val readings = listOf(
        "OPERATING MODE" to d.mode,
        "BATTERY VOLTAGE" to "%.2f V".format(d.voltageV),
        "TEMPERATURE" to "%.1f °C".format(d.tempC),
        "CURRENT" to "%.3f A".format(d.currentA),
        "GAS FW AVG" to "${d.mq2Raw} ADC · ${d.mq2State}",
        "RELAY FEEDBACK" to if (d.relayOn) "ON" else "OFF"
    )
    val activeCount = flags.count { it.active }

    BatshieldDialogShell(
        title = "LIVE SYSTEM SNAPSHOT",
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            readings.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    pair.forEach { (k, v) ->
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Card)
                                .border(1.dp, Border, RoundedCornerShape(8.dp))
                                .padding(10.dp)
                        ) {
                            Text(k, color = Muted, fontFamily = SpaceGroteskFontFamily, fontWeight = FontWeight.Bold, fontSize = 8.5.sp)
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(v, color = TextPrimary, fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "ACTIVE FLAGS",
                color = TextPrimary,
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp
            )

            flags.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    pair.forEach { flag ->
                        val color = if (flag.active) Red else Green
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Card)
                                .border(1.dp, if (flag.active) Red else Border, RoundedCornerShape(8.dp))
                                .padding(9.dp)
                        ) {
                            Text(
                                text = if (flag.active) "● ACTIVE" else "● CLEAR",
                                color = color,
                                fontFamily = SpaceGroteskFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.sp
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = flag.title,
                                color = TextPrimary,
                                fontFamily = SpaceGroteskFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.5.sp
                            )
                            Text(
                                text = flag.detail,
                                color = Muted,
                                fontFamily = InterFontFamily,
                                fontSize = 9.sp
                            )
                        }
                    }
                    if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$activeCount active flag(s) · ${state.activeTriggers} trigger(s)",
                color = if (activeCount > 0) Amber else Green,
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp
            )
            ConsoleActionButton(text = "CLOSE", fg = TextPrimary, onClick = onDismiss)
        }
    }
}
