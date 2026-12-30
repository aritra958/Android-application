package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.BatshieldConstants
import com.example.data.BatshieldUiState
import com.example.data.BatteryProfile
import com.example.ui.components.BatteryProfileEditorDialog
import com.example.ui.components.BatteryProfileManagerDialog
import com.example.ui.components.ConditionSummaryCard
import com.example.ui.components.ConnectionDialog
import com.example.ui.components.DiagnosticsDialog
import com.example.ui.components.FaultBannerCard
import com.example.ui.components.GasSensorPanelCard
import com.example.ui.components.LiveTrendChartCard
import com.example.ui.components.SavedReportsDrawerContent
import com.example.ui.components.SensorCard
import com.example.ui.components.SnapshotDialog
import com.example.ui.components.TopConsoleBar
import com.example.ui.components.VoltageBannerCard
import com.example.ui.theme.Amber
import com.example.ui.theme.Bg
import com.example.ui.theme.Border
import com.example.ui.theme.Cyan
import com.example.ui.theme.Gold
import com.example.ui.theme.Green
import com.example.ui.theme.Panel
import com.example.ui.theme.Red
import com.example.ui.theme.TextPrimary
import kotlinx.coroutines.launch

@Composable
fun BatshieldDashboardScreen(
    viewModel: BatshieldViewModel
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var showProfileModal by remember { mutableStateOf(false) }
    var editingProfilePair by remember { mutableStateOf<Pair<Int?, BatteryProfile>?>(null) }
    var showConnectionModal by remember { mutableStateOf(false) }
    var showDiagnosticsModal by remember { mutableStateOf(false) }
    var showSnapshotModal by remember { mutableStateOf(false) }

    val csvExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) viewModel.exportCsvToUri(uri)
    }

    val jsonExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) viewModel.exportJsonToUri(uri)
    }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val onOpenDrawer = remember(scope, drawerState) { { scope.launch { drawerState.open() }; Unit } }
    val onCloseDrawer = remember(scope, drawerState) { { scope.launch { drawerState.close() }; Unit } }
    val onOpenProfiles = remember { { showProfileModal = true } }
    val onOpenConnection = remember(viewModel) {
        {
            viewModel.refreshUsbDevices()
            showConnectionModal = true
        }
    }
    val onOpenSnapshot = remember { { showSnapshotModal = true } }
    val onSaveManualReport = remember(viewModel) { { viewModel.saveReport(auto = false) } }
    val onToggleDemo = remember(viewModel) { { viewModel.toggleSimulation() } }
    val onZero = remember(viewModel) { { viewModel.sendZeroCommand() } }
    val onExportCsv = remember(csvExportLauncher) { { csvExportLauncher.launch("batshield_reports.csv") } }
    val onExportJson = remember(jsonExportLauncher) { { jsonExportLauncher.launch("batshield_reports.json") } }
    val onDeleteSelected = remember(viewModel) { { viewModel.deleteSelectedReports() } }
    val onToggleReportSelect = remember(viewModel) { { id: String -> viewModel.toggleReportSelection(id) } }

    BackHandler(enabled = drawerState.isOpen) {
        onCloseDrawer()
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        scrimColor = Bg.copy(alpha = 0.72f),
        drawerContent = {
            SavedReportsDrawerContent(
                reports = state.reports,
                selectedIds = state.selectedReportIds,
                onClose = onCloseDrawer,
                onSaveSession = onSaveManualReport,
                onExportCsv = onExportCsv,
                onExportJson = onExportJson,
                onDeleteSelected = onDeleteSelected,
                onToggleSelect = onToggleReportSelect,
                modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
            )
        }
    ) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .background(Bg),
            containerColor = Bg,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = {
                SnackbarHost(hostState = snackbarHostState) { data ->
                    Snackbar(
                        snackbarData = data,
                        containerColor = Panel,
                        contentColor = TextPrimary,
                        actionColor = Cyan,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }
        ) { innerPadding ->
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                val isWide = maxWidth >= 720.dp

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TopConsoleBar(
                        activeProfileName = state.activeProfile.name,
                        connectionState = state.connectionState,
                        onOpenDrawer = onOpenDrawer,
                        onOpenProfiles = onOpenProfiles,
                        onOpenConnection = onOpenConnection,
                        onOpenSnapshot = onOpenSnapshot,
                        onSaveReport = onSaveManualReport,
                        onToggleDemo = onToggleDemo,
                        onZero = onZero
                    )

                    FaultBannerCard(state = state)

                    VoltageBannerCard(state = state)

                    if (isWide) {
                        WideSensorCluster(state = state)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LiveTrendChartCard(
                                history = state.history,
                                modifier = Modifier.weight(1f)
                            )
                            ConditionSummaryCard(
                                state = state,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    } else {
                        CompactSensorCluster(state = state)
                        LiveTrendChartCard(history = state.history)
                        ConditionSummaryCard(state = state)
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                }
            }
        }
    }

    if (showProfileModal) {
        BatteryProfileManagerDialog(
            profiles = state.profiles,
            activeIndex = state.activeProfileIndex,
            onSelect = { viewModel.selectProfile(it) },
            onEdit = { idx ->
                editingProfilePair = idx to state.profiles[idx]
            },
            onAdd = {
                editingProfilePair = null to BatteryProfile(
                    name = "Custom Profile ${state.profiles.size + 1}",
                    full = 12.70,
                    nominal = 12.00,
                    low = 11.50,
                    critical = 10.50,
                    overcharge = 15.00,
                    cells = 1
                )
            },
            onDismiss = { showProfileModal = false }
        )
    }

    editingProfilePair?.let { (editIdx, initial) ->
        BatteryProfileEditorDialog(
            initial = initial,
            isNew = editIdx == null,
            onSave = { saved ->
                viewModel.saveProfile(saved, editIdx)
                editingProfilePair = null
            },
            onDismiss = { editingProfilePair = null }
        )
    }

    if (showConnectionModal) {
        ConnectionDialog(
            state = state,
            onRefreshUsb = { viewModel.refreshUsbDevices() },
            onSelectUsbDevice = { viewModel.selectUsbDevice(it) },
            onToggleUsb = { viewModel.toggleUsbSerial() },
            onWifiIpChange = { viewModel.updateWifiIp(it) },
            onWifiPortChange = { viewModel.updateWifiPort(it) },
            onToggleWifi = { viewModel.toggleWifiTcp() },
            onZero = { viewModel.sendZeroCommand() },
            onOpenDiagnostics = { showDiagnosticsModal = true },
            onDismiss = { showConnectionModal = false }
        )
    }

    if (showDiagnosticsModal) {
        DiagnosticsDialog(
            rows = viewModel.buildDiagnosticRows(),
            onDismiss = { showDiagnosticsModal = false }
        )
    }

    if (showSnapshotModal) {
        SnapshotDialog(
            state = state,
            flags = viewModel.buildSnapshotFlags(),
            onDismiss = { showSnapshotModal = false }
        )
    }
}

@Composable
private fun CompactSensorCluster(state: BatshieldUiState) {
    val d = state.latest
    val tempColor = when {
        d.tempC >= BatshieldConstants.TEMP_CRIT_C -> Red
        d.tempC >= BatshieldConstants.TEMP_WARN_C -> Amber
        else -> Cyan
    }
    val rotColor = if (d.rot >= BatshieldConstants.ROT_WARN_C_PER_S) Red else Cyan
    val fsrColor = if (d.fsrSat || d.fsrN >= 8.0) Red else Green
    val currColor = when {
        d.currentNormA >= BatshieldConstants.CURR_OVERCURRENT_A -> Red
        d.currentA >= 0.02 -> Gold
        else -> TextPrimary
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // MQ-2 Animated Dial (Hero instrument)
        GasSensorPanelCard(state = state)

        // 2x2 sensor grid
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SensorCard(
                title = "TEMP. RATE OF RISE",
                valueText = "%.2f °C/s".format(d.rot),
                subtitle = "DS18B20 • °C/s",
                fraction = (d.rot / 1.0).toFloat(),
                accentColor = rotColor,
                modifier = Modifier.weight(1f)
            )
            SensorCard(
                title = "TEMPERATURE",
                valueText = "%.1f °C".format(d.tempC),
                subtitle = "DS18B20 • °C",
                fraction = (d.tempC / 60.0).toFloat(),
                accentColor = tempColor,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SensorCard(
                title = "CASE FORCE",
                valueText = if (d.fsrSat) "SAT" else "%.2f N".format(d.fsrN),
                subtitle = "FSR 402 • N",
                fraction = if (d.fsrSat) 1f else (d.fsrN / 10.0).toFloat(),
                accentColor = fsrColor,
                modifier = Modifier.weight(1f)
            )
            SensorCard(
                title = "CHARGING CURRENT",
                valueText = "%.3f A".format(d.currentA),
                subtitle = "lim %.2fA  dADC:%d".format(BatshieldConstants.CURR_OVERCURRENT_A, d.deltaAdc),
                fraction = (d.currentA / 0.25).toFloat(),
                accentColor = if (d.currentNormA >= BatshieldConstants.CURR_OVERCURRENT_A) Red else Gold,
                valueColor = currColor,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun WideSensorCluster(state: BatshieldUiState) {
    val d = state.latest
    val tempColor = when {
        d.tempC >= BatshieldConstants.TEMP_CRIT_C -> Red
        d.tempC >= BatshieldConstants.TEMP_WARN_C -> Amber
        else -> Cyan
    }
    val rotColor = if (d.rot >= BatshieldConstants.ROT_WARN_C_PER_S) Red else Cyan
    val fsrColor = if (d.fsrSat || d.fsrN >= 8.0) Red else Green
    val currColor = when {
        d.currentNormA >= BatshieldConstants.CURR_OVERCURRENT_A -> Red
        d.currentA >= 0.02 -> Gold
        else -> TextPrimary
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SensorCard(
                title = "TEMP. RATE OF RISE",
                valueText = "%.2f °C/s".format(d.rot),
                subtitle = "DS18B20 • °C/s",
                fraction = (d.rot / 1.0).toFloat(),
                accentColor = rotColor
            )
            SensorCard(
                title = "TEMPERATURE",
                valueText = "%.1f °C".format(d.tempC),
                subtitle = "DS18B20 • °C",
                fraction = (d.tempC / 60.0).toFloat(),
                accentColor = tempColor
            )
        }
        GasSensorPanelCard(
            state = state,
            modifier = Modifier.weight(1.75f)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SensorCard(
                title = "CASE FORCE",
                valueText = if (d.fsrSat) "SAT" else "%.2f N".format(d.fsrN),
                subtitle = "FSR 402 • N",
                fraction = if (d.fsrSat) 1f else (d.fsrN / 10.0).toFloat(),
                accentColor = fsrColor
            )
            SensorCard(
                title = "CHARGING CURRENT",
                valueText = "%.3f A".format(d.currentA),
                subtitle = "limit %.2f A  dADC:%d".format(BatshieldConstants.CURR_OVERCURRENT_A, d.deltaAdc),
                fraction = (d.currentA / 0.25).toFloat(),
                accentColor = if (d.currentNormA >= BatshieldConstants.CURR_OVERCURRENT_A) Red else Gold,
                valueColor = currColor
            )
        }
    }
}
