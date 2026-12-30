package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.BatshieldConstants
import com.example.data.BatshieldUiState
import com.example.data.BatteryProfile
import com.example.data.ConnectionState
import com.example.data.DiagnosticRow
import com.example.data.SavedReport
import com.example.data.SerialUsbClient
import com.example.data.SnapshotFlag
import com.example.data.StatusTone
import com.example.data.TelemetryEngine
import com.example.data.WifiTcpClient
import com.example.data.ReportsRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class BatshieldViewModel(application: Application) : AndroidViewModel(application) {

    private val engine = TelemetryEngine()
    private val repository = ReportsRepository(application.applicationContext)

    private val _uiState = MutableStateFlow(BatshieldUiState())
    val uiState: StateFlow<BatshieldUiState> = _uiState.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var simJob: Job? = null
    private var autosaveJob: Job? = null
    private var lastAutosaveMs: Long = System.currentTimeMillis()
    private var resumeSimOnStart: Boolean = false

    private val usbClient = SerialUsbClient(
        context = application.applicationContext,
        scope = viewModelScope,
        onLineReceived = { line -> handleIncomingJsonLine(line) },
        onConnected = { device ->
            engine.resetGasState()
            _uiState.update {
                it.copy(
                    connectionState = ConnectionState.UsbConnected(device.productName),
                    selectedUsbDeviceId = device.deviceId
                )
            }
            emitMessage("USB-C connected: ${device.productName}")
        },
        onDisconnected = { reason ->
            _uiState.update {
                if (it.connectionState is ConnectionState.UsbConnected || it.connectionState is ConnectionState.Connecting) {
                    it.copy(connectionState = ConnectionState.Disconnected)
                } else it
            }
            if (!reason.isNullOrBlank()) emitMessage(reason)
        },
        onDevicesChanged = { devices ->
            _uiState.update { current ->
                val selected = current.selectedUsbDeviceId?.takeIf { id -> devices.any { it.deviceId == id } }
                    ?: devices.firstOrNull()?.deviceId
                current.copy(usbDevices = devices, selectedUsbDeviceId = selected)
            }
        },
        onError = { msg ->
            _uiState.update { it.copy(connectionState = ConnectionState.Error(msg)) }
            emitMessage(msg)
        }
    )

    private val wifiClient = WifiTcpClient(
        scope = viewModelScope,
        onLineReceived = { line -> handleIncomingJsonLine(line) },
        onConnected = { ip, port ->
            engine.resetGasState()
            _uiState.update {
                it.copy(connectionState = ConnectionState.WifiConnected(ip, port))
            }
            emitMessage("Wi-Fi TCP connected: $ip:$port")
        },
        onDisconnected = { reason ->
            _uiState.update {
                if (it.connectionState is ConnectionState.WifiConnected || it.connectionState is ConnectionState.Connecting) {
                    it.copy(connectionState = ConnectionState.Disconnected)
                } else it
            }
            if (!reason.isNullOrBlank()) emitMessage(reason)
        },
        onError = { msg ->
            _uiState.update { it.copy(connectionState = ConnectionState.Error(msg)) }
            emitMessage(msg)
        }
    )

    init {
        usbClient.registerReceiver()
        refreshUsbDevices()
        viewModelScope.launch {
            val savedReports = repository.loadReports()
            val (profiles, activeIdx) = repository.loadProfiles()
            _uiState.update { current ->
                val next = current.copy(
                    reports = savedReports,
                    profiles = profiles,
                    activeProfileIndex = activeIdx
                )
                applySnapshot(next, engine.recomputeSnapshot(next.activeProfile))
            }
        }
        startAutosaveLoop()
    }

    fun onLifecycleStart() {
        refreshUsbDevices()
        if (autosaveJob == null || autosaveJob?.isActive != true) {
            startAutosaveLoop()
        }
        if (resumeSimOnStart && !usbClient.isConnected && !wifiClient.isConnected) {
            resumeSimOnStart = false
            startSimulationInternal()
        }
    }

    fun onLifecycleStop() {
        autosaveJob?.cancel()
        autosaveJob = null
        if (simJob?.isActive == true) {
            resumeSimOnStart = true
            simJob?.cancel()
            simJob = null
        }
    }

    fun onHostDestroyFinishing() {
        stopAllConnections()
    }

    fun refreshUsbDevices() {
        val devices = usbClient.listSerialDevices()
        _uiState.update { current ->
            val selected = current.selectedUsbDeviceId?.takeIf { id -> devices.any { it.deviceId == id } }
                ?: devices.firstOrNull()?.deviceId
            current.copy(usbDevices = devices, selectedUsbDeviceId = selected)
        }
    }

    fun selectUsbDevice(deviceId: Int) {
        _uiState.update { it.copy(selectedUsbDeviceId = deviceId) }
    }

    fun updateWifiIp(ip: String) {
        _uiState.update { it.copy(wifiIp = ip) }
    }

    fun updateWifiPort(port: String) {
        _uiState.update { it.copy(wifiPort = port) }
    }

    fun toggleUsbSerial() {
        if (usbClient.isConnected) {
            usbClient.disconnect("USB-C disconnected")
            return
        }
        val selectedId = _uiState.value.selectedUsbDeviceId
        stopAllConnections(updateToDisconnected = false)
        _uiState.update { it.copy(connectionState = ConnectionState.Connecting("USB-C OTG")) }
        usbClient.connect(selectedId)
    }

    fun toggleWifiTcp() {
        if (wifiClient.isConnected) {
            wifiClient.disconnect("Wi-Fi TCP disconnected")
            return
        }
        val state = _uiState.value
        stopAllConnections(updateToDisconnected = false)
        _uiState.update { it.copy(connectionState = ConnectionState.Connecting("${state.wifiIp}:${state.wifiPort}")) }
        wifiClient.connect(state.wifiIp, state.wifiPort)
    }

    fun toggleSimulation() {
        if (simJob?.isActive == true) {
            resumeSimOnStart = false
            simJob?.cancel()
            simJob = null
            _uiState.update { it.copy(connectionState = ConnectionState.Disconnected) }
            emitMessage("Visitor demo stopped")
            return
        }
        stopAllConnections(updateToDisconnected = false)
        engine.resetGasState()
        startSimulationInternal()
        emitMessage("Visitor demo started (1 Hz simulated telemetry)")
    }

    private fun startSimulationInternal() {
        simJob?.cancel()
        _uiState.update { it.copy(connectionState = ConnectionState.Simulated) }
        simJob = viewModelScope.launch {
            while (isActive) {
                val activeProfile = _uiState.value.activeProfile
                val snap = engine.stepSimulation(activeProfile)
                _uiState.update { applySnapshot(it, snap) }
                delay(1000L)
            }
        }
    }

    fun sendZeroCommand() {
        when {
            usbClient.isConnected -> viewModelScope.launch {
                val res = usbClient.writeZeroCommand()
                emitMessage(
                    if (res.isSuccess) "Re-zero command (Z) sent over USB-C."
                    else "USB re-zero failed: ${res.exceptionOrNull()?.message}"
                )
            }
            wifiClient.isConnected -> viewModelScope.launch {
                val res = wifiClient.writeZeroCommand()
                emitMessage(
                    if (res.isSuccess) "Re-zero command (Z) sent over Wi-Fi."
                    else "Wi-Fi re-zero failed: ${res.exceptionOrNull()?.message}"
                )
            }
            else -> {
                _uiState.update { current ->
                    applySnapshot(current, engine.applyLocalZero(current.activeProfile))
                }
                emitMessage("No hardware link active — cleared current/zero-error locally.")
            }
        }
    }

    fun selectProfile(index: Int) {
        val current = _uiState.value
        if (index !in current.profiles.indices) return
        val profile = current.profiles[index]
        val snap = engine.recomputeSnapshot(profile)
        _uiState.update {
            applySnapshot(it.copy(activeProfileIndex = index), snap)
        }
        persistProfiles()
    }

    fun saveProfile(profile: BatteryProfile, editIndex: Int?) {
        val current = _uiState.value
        val updatedList = current.profiles.toMutableList()
        val selectedIndex = if (editIndex != null && editIndex in updatedList.indices) {
            updatedList[editIndex] = profile
            editIndex
        } else {
            updatedList.add(profile)
            updatedList.lastIndex
        }
        val snap = engine.recomputeSnapshot(updatedList[selectedIndex])
        _uiState.update {
            applySnapshot(
                it.copy(profiles = updatedList, activeProfileIndex = selectedIndex),
                snap
            )
        }
        persistProfiles()
        emitMessage("Saved profile: ${profile.name}")
    }

    private fun persistProfiles() {
        val state = _uiState.value
        viewModelScope.launch {
            repository.saveProfiles(state.profiles, state.activeProfileIndex)
        }
    }

    fun saveReport(auto: Boolean = false) {
        val newReport = engine.buildReport(auto = auto)
        val updated = listOf(newReport) + _uiState.value.reports
        _uiState.update { it.copy(reports = updated) }
        viewModelScope.launch {
            repository.saveReports(updated)
        }
        if (!auto) {
            emitMessage("Session report saved (${newReport.rating})")
        } else {
            emitMessage("Auto-saved 5-min session report")
        }
    }

    fun toggleReportSelection(id: String) {
        _uiState.update { current ->
            val next = current.selectedReportIds.toMutableSet()
            if (!next.add(id)) next.remove(id)
            current.copy(selectedReportIds = next)
        }
    }

    fun deleteSelectedReports() {
        val current = _uiState.value
        if (current.selectedReportIds.isEmpty()) {
            emitMessage("Select one or more reports first.")
            return
        }
        val remaining = current.reports.filterNot { it.id in current.selectedReportIds }
        val deletedCount = current.reports.size - remaining.size
        _uiState.update { it.copy(reports = remaining, selectedReportIds = emptySet()) }
        viewModelScope.launch {
            repository.saveReports(remaining)
        }
        emitMessage("Deleted $deletedCount report(s)")
    }

    fun exportCsvToUri(uri: Uri) {
        val reports = _uiState.value.reports
        if (reports.isEmpty()) {
            emitMessage("No saved reports to export.")
            return
        }
        viewModelScope.launch {
            val content = repository.reportsToCsv(reports)
            val result = repository.writeToUri(uri, content)
            emitMessage(
                if (result.isSuccess) "Exported ${reports.size} report(s) as CSV."
                else "CSV export failed: ${result.exceptionOrNull()?.message}"
            )
        }
    }

    fun exportJsonToUri(uri: Uri) {
        val reports = _uiState.value.reports
        viewModelScope.launch {
            val content = repository.reportsToJson(reports)
            val result = repository.writeToUri(uri, content)
            emitMessage(
                if (result.isSuccess) "Exported ${reports.size} report(s) as JSON."
                else "JSON export failed: ${result.exceptionOrNull()?.message}"
            )
        }
    }

    fun buildDiagnosticRows(): List<DiagnosticRow> {
        val s = _uiState.value
        val d = s.latest
        val p = s.activeProfile
        val linkText = s.connectionState.detailText
        val tempTone = when {
            d.tempC >= BatshieldConstants.TEMP_CRIT_C -> StatusTone.CRITICAL
            d.tempC >= BatshieldConstants.TEMP_WARN_C -> StatusTone.WARNING
            else -> StatusTone.NORMAL
        }
        return listOf(
            DiagnosticRow("Connection", linkText, if (linkText != "DISCONNECTED") StatusTone.NORMAL else StatusTone.WARNING),
            DiagnosticRow("Firmware gas flag", if (d.mq2AlertFw) "ALERT" else "CLEAR", if (d.mq2AlertFw) StatusTone.CRITICAL else StatusTone.NORMAL),
            DiagnosticRow("Application gas state", d.mq2State, if (d.mq2Alert) StatusTone.CRITICAL else StatusTone.MUTED),
            DiagnosticRow(
                "Temperature",
                "%.1f °C / warn %.1f / crit %.1f".format(d.tempC, BatshieldConstants.TEMP_WARN_C, BatshieldConstants.TEMP_CRIT_C),
                tempTone
            ),
            DiagnosticRow("Battery profile", p.name, StatusTone.INFO),
            DiagnosticRow(
                "Voltage limits",
                "crit %.2fV · low %.2fV · over %.2fV".format(p.critical, p.low, p.overcharge),
                StatusTone.MUTED
            ),
            DiagnosticRow(
                "Charging current",
                "%.3f A / limit %.2f A".format(d.currentA, BatshieldConstants.CURR_OVERCURRENT_A),
                if (d.currentA >= BatshieldConstants.CURR_OVERCURRENT_A) StatusTone.CRITICAL else StatusTone.NORMAL
            ),
            DiagnosticRow(
                "Gas firmware average",
                "${d.mq2Raw} ADC / alert ${BatshieldConstants.GAS_WARN_LEVEL} / clear ${BatshieldConstants.GAS_CLEAR_LEVEL}",
                if (d.mq2Alert) StatusTone.CRITICAL else StatusTone.NORMAL
            ),
            DiagnosticRow(
                "Active trigger count",
                "${s.activeTriggers} / buzzer gate ${BatshieldConstants.BUZZER_MIN_TRIGGERS}",
                if (s.buzzerWouldSound) StatusTone.CRITICAL else StatusTone.MUTED
            ),
            DiagnosticRow("Relay feedback", if (d.relayOn) "ON" else "OFF", if (d.relayOn) StatusTone.NORMAL else StatusTone.MUTED),
            DiagnosticRow("Firmware fault bit", if (d.fault) "ACTIVE" else "CLEAR", if (d.fault) StatusTone.CRITICAL else StatusTone.NORMAL)
        )
    }

    fun buildSnapshotFlags(): List<SnapshotFlag> {
        val d = _uiState.value.latest
        val p = _uiState.value.activeProfile
        return listOf(
            SnapshotFlag("TEMPERATURE WARNING", d.tempC >= BatshieldConstants.TEMP_WARN_C, "≥ %.1f °C".format(BatshieldConstants.TEMP_WARN_C)),
            SnapshotFlag("TEMPERATURE CRITICAL", d.tempC >= BatshieldConstants.TEMP_CRIT_C, "≥ %.1f °C".format(BatshieldConstants.TEMP_CRIT_C)),
            SnapshotFlag("RAPID TEMPERATURE RISE", d.rot >= BatshieldConstants.ROT_WARN_C_PER_S, "≥ %.2f °C/s".format(BatshieldConstants.ROT_WARN_C_PER_S)),
            SnapshotFlag("GAS THRESHOLD", d.mq2Alert, "≥ ${BatshieldConstants.GAS_WARN_LEVEL} ADC"),
            SnapshotFlag("CASE-FORCE SATURATION", d.fsrSat, "FSR 402 saturation flag"),
            SnapshotFlag("OVERCURRENT", d.currentA >= BatshieldConstants.CURR_OVERCURRENT_A, "≥ %.2f A actual current".format(BatshieldConstants.CURR_OVERCURRENT_A)),
            SnapshotFlag("CURRENT ZERO ERROR", d.zeroErr, "ACS712 zero calibration"),
            SnapshotFlag("VOLTAGE OUT OF PROFILE", d.voltageV > 0.1 && (d.voltageV < p.low || d.voltageV > p.overcharge), "low %.2f V · over %.2f V".format(p.low, p.overcharge)),
            SnapshotFlag("FIRMWARE FAULT BIT", d.fault, "Firmware fault flag")
        )
    }

    private fun handleIncomingJsonLine(line: String) {
        val activeProfile = _uiState.value.activeProfile
        val snap = engine.ingestJsonLine(line, activeProfile)
        if (snap != null) {
            _uiState.update { applySnapshot(it, snap) }
        }
    }

    private fun startAutosaveLoop() {
        autosaveJob?.cancel()
        autosaveJob = viewModelScope.launch {
            while (isActive) {
                delay(5000L)
                val now = System.currentTimeMillis()
                if (now - lastAutosaveMs >= BatshieldConstants.AUTOSAVE_INTERVAL_SEC * 1000L &&
                    _uiState.value.history.size > 3
                ) {
                    lastAutosaveMs = now
                    saveReport(auto = true)
                }
            }
        }
    }

    private fun stopAllConnections(updateToDisconnected: Boolean = true) {
        resumeSimOnStart = false
        simJob?.cancel()
        simJob = null
        usbClient.disconnect(reason = null)
        wifiClient.disconnect(reason = null)
        if (updateToDisconnected) {
            _uiState.update { it.copy(connectionState = ConnectionState.Disconnected) }
        }
    }

    private fun applySnapshot(
        current: BatshieldUiState,
        snap: TelemetryEngine.EngineSnapshot
    ): BatshieldUiState = current.copy(
        latest = snap.latest,
        history = snap.history,
        chargeSeconds = snap.chargeSeconds,
        warningEvents = snap.warningEvents,
        cutoffEvents = snap.cutoffEvents,
        peakTemp = snap.peakTemp,
        peakCurrent = snap.peakCurrent,
        minVolt = snap.minVolt,
        maxVolt = snap.maxVolt,
        buzzerFireCount = snap.buzzerFireCount,
        activeTriggers = snap.activeTriggers,
        buzzerWouldSound = snap.buzzerWouldSound,
        ledStates = snap.ledStates,
        activeFaultMessages = snap.activeFaultMessages,
        faultBannerTone = snap.faultBannerTone,
        condition = snap.condition,
        rating = snap.rating,
        packetsReceived = snap.packetsReceived,
        parseErrors = snap.parseErrors
    )

    private fun emitMessage(msg: String) {
        _messages.tryEmit(msg)
    }

    override fun onCleared() {
        super.onCleared()
        autosaveJob?.cancel()
        simJob?.cancel()
        usbClient.release()
        wifiClient.release()
    }
}
