package com.example.data

import androidx.compose.runtime.Immutable
import kotlin.math.abs

object BatshieldConstants {
    // Buzzer + relay cutoff gate (firmware v6.9 compatible logic)
    const val BUZZER_MIN_TRIGGERS = 2
    const val RELAY_CUTOFF_MIN_TRIGGERS = 2

    // Current — physical current threshold (firmware v6.9 compatible)
    const val OVERCURRENT_NORM_FACTOR = 1.0
    const val CURR_OVERCURRENT_A = 0.20
    const val CURR_MOTOR_NOMINAL_A = 0.20

    // Gas (MQ-2) — firmware v6.9 provides a 10-sample averaged ADC value
    const val GAS_ADC_MAX = 4095
    const val GAS_DIAL_MAX = 1000
    const val GAS_SATURATION_THRESHOLD = 3900
    const val GAS_WARN_LEVEL = 400
    const val GAS_CLEAR_LEVEL = 360
    const val GAS_ELEVATED_LEVEL = 200
    const val GAS_WARMUP_SEC = 60L

    // Thermal thresholds — firmware v6.9
    const val TEMP_WARN_C = 30.0
    const val TEMP_CRIT_C = 32.0
    const val ROT_WARN_C_PER_S = 0.5

    // Auto-save (5 minutes)
    const val AUTOSAVE_INTERVAL_SEC = 300L

    // History buffer for live trend chart
    const val HISTORY_MAX_POINTS = 90

    // Connectivity defaults
    const val DEFAULT_USB_BAUD = 115200
    const val DEFAULT_WIFI_IP = "192.168.4.1"
    const val DEFAULT_WIFI_PORT = 23
}

@Immutable
data class BatteryProfile(
    val name: String,
    val full: Double,
    val nominal: Double,
    val low: Double,
    val critical: Double,
    val overcharge: Double,
    val cells: Int
)

val DEFAULT_BATTERY_PROFILES = listOf(
    BatteryProfile("12V Lead-Acid", 12.70, 11.90, 11.50, 10.50, 15.00, 1),
    BatteryProfile("12V AGM", 12.85, 12.00, 11.70, 10.50, 15.00, 1),
    BatteryProfile("12V LiFePO4", 14.40, 13.20, 12.00, 10.00, 15.20, 4),
    BatteryProfile("12V Test Pack", 12.60, 11.80, 11.40, 10.00, 14.80, 1)
)

sealed interface ProfileValidationResult {
    data class Valid(val profile: BatteryProfile) : ProfileValidationResult
    data class Invalid(val message: String) : ProfileValidationResult
}

fun validateBatteryProfile(
    nameRaw: String,
    fullRaw: String,
    nominalRaw: String,
    lowRaw: String,
    criticalRaw: String,
    overchargeRaw: String,
    cellsRaw: String
): ProfileValidationResult {
    val name = nameRaw.trim()
    if (name.isEmpty()) return ProfileValidationResult.Invalid("Enter a profile name.")
    if (name.length > 48) return ProfileValidationResult.Invalid("Keep the profile name under 49 characters.")

    val full = fullRaw.trim().toDoubleOrNull()
    val nominal = nominalRaw.trim().toDoubleOrNull()
    val low = lowRaw.trim().toDoubleOrNull()
    val critical = criticalRaw.trim().toDoubleOrNull()
    val overcharge = overchargeRaw.trim().toDoubleOrNull()
    val cells = cellsRaw.trim().toIntOrNull()

    if (full == null || nominal == null || low == null || critical == null || overcharge == null || cells == null) {
        return ProfileValidationResult.Invalid("Enter valid numeric values in every field.")
    }

    val allVolts = listOf(full, nominal, low, critical, overcharge)
    if (allVolts.any { !it.isFinite() || it <= 0.0 || it > 100.0 }) {
        return ProfileValidationResult.Invalid("Voltage values must be finite and between 0 and 100 V.")
    }

    if (!(critical < low && low <= nominal && nominal <= full && full < overcharge)) {
        return ProfileValidationResult.Invalid(
            "Required order: Critical < Low ≤ Nominal ≤ Full < Overcharge."
        )
    }

    if (cells !in 1..24) {
        return ProfileValidationResult.Invalid("Cell count must be between 1 and 24.")
    }

    return ProfileValidationResult.Valid(
        BatteryProfile(
            name = name,
            full = full,
            nominal = nominal,
            low = low,
            critical = critical,
            overcharge = overcharge,
            cells = cells
        )
    )
}

enum class StatusTone { NORMAL, WARNING, CRITICAL, INFO, MUTED }

@Immutable
data class TelemetryReading(
    val mode: String = "WORKING",
    val tempC: Double = 0.0,
    val rot: Double = 0.0,
    val mq2Raw: Int = 0,
    val mq2RawRaw: Int = 0,
    val mq2Alert: Boolean = false,
    val mq2AlertFw: Boolean = false,
    val mq2State: String = "STANDBY",
    val voltageV: Double = 0.0,
    val currentA: Double = 0.0,
    val currentNormA: Double = 0.0,
    val deltaAdc: Int = 0,
    val fsrN: Double = 0.0,
    val fsrSat: Boolean = false,
    val relayOn: Boolean = false,
    val fault: Boolean = false,
    val zeroErr: Boolean = false,
    val activeTriggers: Int = 0,
    val buzzerWouldSound: Boolean = false
)

@Immutable
data class HistorySample(
    val tempC: Double,
    val currentA: Double,
    val mq2Raw: Int,
    val voltageV: Double
)

@Immutable
data class SavedReport(
    val id: String,
    val savedAt: String,
    val type: String,
    val peakTemp: String,
    val peakCurr: String,
    val rating: String
)

@Immutable
data class ConditionSummary(
    val score: Int,
    val statusLabel: String,
    val tone: StatusTone,
    val factorsText: String
)

@Immutable
data class RatingResult(
    val label: String,
    val tone: StatusTone
)

@Immutable
data class LedStates(
    val cutOff: Boolean = false,
    val gasOrFault: Boolean = false,
    val thermal: Boolean = false,
    val voltage: Boolean = false,
    val caseForce: Boolean = false
)

@Immutable
data class DiagnosticRow(
    val key: String,
    val value: String,
    val tone: StatusTone
)

@Immutable
data class SnapshotFlag(
    val title: String,
    val active: Boolean,
    val detail: String
)

@Immutable
data class UsbDeviceInfo(
    val deviceId: Int,
    val deviceName: String,
    val vendorId: Int,
    val productId: Int,
    val productName: String
) {
    val label: String
        get() = "$productName (VID:${vendorId.toString(16).uppercase()} PID:${productId.toString(16).uppercase()})"
}

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data class Connecting(val label: String) : ConnectionState
    data object Simulated : ConnectionState
    data class UsbConnected(val deviceLabel: String) : ConnectionState
    data class WifiConnected(val ip: String, val port: Int) : ConnectionState
    data class Error(val message: String) : ConnectionState

    val shortTag: String
        get() = when (this) {
            is Disconnected -> "DISCONNECTED"
            is Connecting -> "CONNECTING"
            is Simulated -> "SIMULATED"
            is UsbConnected -> "USB-C"
            is WifiConnected -> "WiFi"
            is Error -> "ERROR"
        }

    val detailText: String
        get() = when (this) {
            is Disconnected -> "DISCONNECTED"
            is Connecting -> "CONNECTING: $label"
            is Simulated -> "SIMULATED (demo mode)"
            is UsbConnected -> "USB-C: $deviceLabel"
            is WifiConnected -> "WiFi: $ip:$port"
            is Error -> "ERROR: $message"
        }

    val isHardwareConnected: Boolean
        get() = this is UsbConnected || this is WifiConnected
}

@Immutable
data class BatshieldUiState(
    val latest: TelemetryReading = TelemetryReading(),
    val history: List<HistorySample> = emptyList(),
    val profiles: List<BatteryProfile> = DEFAULT_BATTERY_PROFILES,
    val activeProfileIndex: Int = 0,
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val usbDevices: List<UsbDeviceInfo> = emptyList(),
    val selectedUsbDeviceId: Int? = null,
    val wifiIp: String = BatshieldConstants.DEFAULT_WIFI_IP,
    val wifiPort: String = BatshieldConstants.DEFAULT_WIFI_PORT.toString(),
    val chargeSeconds: Int = 0,
    val warningEvents: Int = 0,
    val cutoffEvents: Int = 0,
    val peakTemp: Double? = null,
    val peakCurrent: Double = 0.0,
    val minVolt: Double? = null,
    val maxVolt: Double? = null,
    val buzzerFireCount: Int = 0,
    val activeTriggers: Int = 0,
    val buzzerWouldSound: Boolean = false,
    val ledStates: LedStates = LedStates(),
    val activeFaultMessages: List<String> = emptyList(),
    val faultBannerTone: StatusTone = StatusTone.NORMAL,
    val condition: ConditionSummary = ConditionSummary(
        score = 90,
        statusLabel = "OPTIMAL — NOMINAL",
        tone = StatusTone.NORMAL,
        factorsText = "Factors: V-none"
    ),
    val rating: RatingResult = RatingResult("GOOD", StatusTone.NORMAL),
    val reports: List<SavedReport> = emptyList(),
    val selectedReportIds: Set<String> = emptySet(),
    val packetsReceived: Long = 0L,
    val parseErrors: Long = 0L
) {
    val activeProfile: BatteryProfile
        get() = profiles.getOrElse(activeProfileIndex) { DEFAULT_BATTERY_PROFILES.first() }
}

fun formatDuration(totalSec: Int): String {
    val mins = totalSec / 60
    val secs = totalSec % 60
    return "%02d:%02d".format(mins, secs)
}

fun formatPeakTemp(peakTemp: Double?): String =
    if (peakTemp == null) "--" else "%.1f °C".format(peakTemp)

fun formatVoltageRange(minVolt: Double?, maxVolt: Double?): String =
    if (minVolt == null || maxVolt == null) "--" else "%.1f–%.1f V".format(minVolt, maxVolt)

fun formatSignedOrZero(value: Double): Double = if (abs(value) < 1e-9) 0.0 else value
