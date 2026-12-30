package com.example.data

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Pure Kotlin port of BatshieldApp telemetry logic from
 * BATSHIELD_Professional_v6_9_0p2A.py.
 */
class TelemetryEngine(
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private var gasFirstSeenMs: Long? = null
    private var gasAlertApp: Boolean = false
    private var gasState: String = "STANDBY"
    private var gasFiltered: Int = 0
    private var gasRawLast: Int = 0
    private var gasSaturated: Boolean = false

    private var prevFault: Boolean = false
    private var prevBuzzerSound: Boolean = false
    private var wasRelayEnergized: Boolean = false
    private var simTick: Int = 0

    private var latest: TelemetryReading = TelemetryReading()
    private val history: ArrayDeque<HistorySample> = ArrayDeque()

    private var chargeSeconds: Int = 0
    private var warningEvents: Int = 0
    private var cutoffEvents: Int = 0
    private var peakTemp: Double? = null
    private var peakCurrent: Double = 0.0
    private var minVolt: Double? = null
    private var maxVolt: Double? = null
    private var buzzerFireCount: Int = 0
    private var packetsReceived: Long = 0L
    private var parseErrors: Long = 0L

    fun resetGasState() {
        gasFirstSeenMs = null
        gasAlertApp = false
        gasState = "STANDBY"
        gasFiltered = 0
        gasRawLast = 0
        gasSaturated = false
    }

    fun applyLocalZero(profile: BatteryProfile): EngineSnapshot {
        latest = latest.copy(
            deltaAdc = 0,
            currentA = 0.0,
            currentNormA = 0.0,
            zeroErr = false
        )
        return recomputeSnapshot(profile)
    }

    fun recordParseError() {
        parseErrors += 1
    }

    fun ingestJsonLine(line: String, profile: BatteryProfile): EngineSnapshot? {
        val trimmed = line.trim()
        if (!trimmed.startsWith("{")) return null
        return try {
            val json = JSONObject(trimmed)
            packetsReceived += 1
            ingestJsonObject(json, profile)
        } catch (_: Exception) {
            parseErrors += 1
            null
        }
    }

    fun ingestJsonObject(obj: JSONObject, profile: BatteryProfile): EngineSnapshot {
        val mode = obj.optString("mode", latest.mode).ifBlank { "WORKING" }
        val tempC = obj.optDoubleSafe("tempC", latest.tempC)
        val rot = max(0.0, obj.optDoubleSafe("rot", 0.0))
        val voltageV = obj.optDoubleSafe("voltageV", latest.voltageV)
        val currentA = max(0.0, obj.optDoubleSafe("currentA", 0.0))
        val currentNormA = currentA * BatshieldConstants.OVERCURRENT_NORM_FACTOR
        val deltaAdc = obj.optIntSafe("deltaAdc", latest.deltaAdc)
        val fsrN = obj.optDoubleSafe("fsrN", latest.fsrN)
        val fsrSat = obj.optBoolean("fsrSat", latest.fsrSat)
        val relayOn = obj.optBoolean("relayOn", latest.relayOn)
        val fault = obj.optBoolean("fault", latest.fault)
        val zeroErr = obj.optBoolean("zeroErr", latest.zeroErr)

        val rawGas = obj.optIntSafe("mq2Raw", 0)
            .coerceIn(0, BatshieldConstants.GAS_ADC_MAX)
        val firmwareGasAlert = when {
            obj.has("mq2Alert") -> obj.optBoolean("mq2Alert", false)
            obj.has("mq2Alert_fw") -> obj.optBoolean("mq2Alert_fw", false)
            else -> false
        }

        val (filteredGas, computedGasState) = processGas(rawGas)
        val combinedGasAlert = firmwareGasAlert || gasAlertApp
        val finalGasState = if (firmwareGasAlert && computedGasState != "SATURATED") {
            "ALERT"
        } else {
            computedGasState
        }

        val interim = TelemetryReading(
            mode = mode,
            tempC = tempC,
            rot = rot,
            mq2Raw = filteredGas,
            mq2RawRaw = rawGas,
            mq2Alert = combinedGasAlert,
            mq2AlertFw = firmwareGasAlert,
            mq2State = finalGasState,
            voltageV = voltageV,
            currentA = currentA,
            currentNormA = currentNormA,
            deltaAdc = deltaAdc,
            fsrN = fsrN,
            fsrSat = fsrSat,
            relayOn = relayOn,
            fault = fault,
            zeroErr = zeroErr
        )

        val activeTriggers = countActiveTriggers(interim, profile)
        val buzzerWouldSound = activeTriggers >= BatshieldConstants.BUZZER_MIN_TRIGGERS

        latest = interim.copy(
            activeTriggers = activeTriggers,
            buzzerWouldSound = buzzerWouldSound
        )

        if (voltageV > 0.1) {
            minVolt = if (minVolt == null) voltageV else min(minVolt!!, voltageV)
            maxVolt = if (maxVolt == null) voltageV else max(maxVolt!!, voltageV)
        }
        if (latest.mode == "CHARGING") {
            chargeSeconds += 1
        }
        val activeFault = latest.fault || latest.mq2Alert || latest.zeroErr
        if (activeFault && !prevFault) {
            warningEvents += 1
        }
        prevFault = activeFault

        if (latest.mode == "CHARGING" && !latest.relayOn && !wasRelayEnergized) {
            cutoffEvents += 1
        }
        wasRelayEnergized = latest.relayOn

        if (buzzerWouldSound && !prevBuzzerSound) {
            buzzerFireCount += 1
        }
        prevBuzzerSound = buzzerWouldSound

        peakTemp = if (peakTemp == null) tempC else max(peakTemp!!, tempC)
        peakCurrent = max(peakCurrent, abs(currentA))

        history.addLast(
            HistorySample(
                tempC = tempC,
                currentA = currentA,
                mq2Raw = filteredGas,
                voltageV = voltageV
            )
        )
        while (history.size > BatshieldConstants.HISTORY_MAX_POINTS) {
            history.removeFirst()
        }

        return recomputeSnapshot(profile)
    }

    fun stepSimulation(profile: BatteryProfile): EngineSnapshot {
        simTick += 1
        val charging = (simTick % 20) >= 4
        val fault = charging && (simTick % 20 == 17)
        val baseVolt = profile.nominal + (if (charging) 1.0 else -0.2) + Random.nextDouble(-0.1, 0.1)
        val voltage = if (fault) profile.overcharge + 0.3 else baseVolt
        val currentA = if (charging) (if (fault) 0.21 else 0.15) else 0.0
        val rawGas = if (fault) 500 else 95 + (simTick % 35)
        val demoTemp = 25.5 + (simTick % 8) * 0.4 + (if (fault) 8.5 else 0.0)

        val packet = JSONObject().apply {
            put("mode", if (charging) "CHARGING" else "WORKING")
            put("tempC", demoTemp)
            put("rot", if (fault) 0.78 else 0.04)
            put("mq2Raw", rawGas)
            put("mq2Alert", rawGas >= BatshieldConstants.GAS_WARN_LEVEL)
            put("voltageV", ((voltage * 100.0).toInt()) / 100.0)
            put("currentA", ((currentA * 1000.0).toInt()) / 1000.0)
            put("deltaAdc", if (charging) (if (fault) 240 else 100) else 0)
            put("fsrN", 1.35 + (if (fault) 4.2 else 0.0))
            put("fsrSat", false)
            put("relayOn", charging && !fault)
            put("fault", fault)
            put("zeroErr", false)
        }
        packetsReceived += 1
        return ingestJsonObject(packet, profile)
    }

    fun recomputeSnapshot(profile: BatteryProfile): EngineSnapshot {
        val activeTriggers = countActiveTriggers(latest, profile)
        val buzzerWouldSound = activeTriggers >= BatshieldConstants.BUZZER_MIN_TRIGGERS
        latest = latest.copy(activeTriggers = activeTriggers, buzzerWouldSound = buzzerWouldSound)

        val isCharging = latest.mode == "CHARGING"
        val v = latest.voltageV
        val temp = latest.tempC
        val rot = latest.rot
        val currNorm = latest.currentNormA

        val ledStates = LedStates(
            cutOff = (isCharging && !latest.relayOn) || currNorm >= BatshieldConstants.CURR_OVERCURRENT_A,
            gasOrFault = latest.mq2Alert || latest.fsrSat || latest.zeroErr || temp >= BatshieldConstants.TEMP_CRIT_C,
            thermal = temp >= BatshieldConstants.TEMP_WARN_C || rot >= BatshieldConstants.ROT_WARN_C_PER_S,
            voltage = (v > 0.1 && (v < profile.low || v > profile.overcharge)) || latest.zeroErr,
            caseForce = latest.fsrSat
        )

        val faults = buildList {
            if (temp >= BatshieldConstants.TEMP_CRIT_C) add("TEMP CRIT %.1f°C".format(temp))
            else if (temp >= BatshieldConstants.TEMP_WARN_C) add("TEMP WARN %.1f°C".format(temp))
            if (rot >= BatshieldConstants.ROT_WARN_C_PER_S) add("RoT RAPID %.2f°C/s".format(rot))
            if (latest.mq2Alert) add("GAS LATCHED (${latest.mq2Raw} ADC)")
            if (latest.fsrSat) add("FSR SATURATED")
            if (currNorm >= BatshieldConstants.CURR_OVERCURRENT_A) add("OVERCURRENT %.2fA".format(currNorm))
            if (latest.zeroErr) add("ACS712 ZERO_ERR")
            if (v > 0.1 && v < profile.low) add("BATT LOW %.2fV".format(v))
            if (v > profile.overcharge) add("BATT OVERCHARGE %.2fV".format(v))
        }

        val bannerTone = if (faults.isEmpty()) {
            StatusTone.NORMAL
        } else {
            val joined = faults.joinToString(" ")
            val isCrit = latest.fault || listOf("CRIT", "OVERCHARGE", "OVERCURRENT", "SATURATED").any { joined.contains(it) }
            if (isCrit) StatusTone.CRITICAL else StatusTone.WARNING
        }

        val condition = computeConditionScore(latest, profile)
        val rating = computeRating()

        return EngineSnapshot(
            latest = latest,
            history = history.toList(),
            chargeSeconds = chargeSeconds,
            warningEvents = warningEvents,
            cutoffEvents = cutoffEvents,
            peakTemp = peakTemp,
            peakCurrent = peakCurrent,
            minVolt = minVolt,
            maxVolt = maxVolt,
            buzzerFireCount = buzzerFireCount,
            activeTriggers = activeTriggers,
            buzzerWouldSound = buzzerWouldSound,
            ledStates = ledStates,
            activeFaultMessages = faults,
            faultBannerTone = bannerTone,
            condition = condition,
            rating = rating,
            packetsReceived = packetsReceived,
            parseErrors = parseErrors
        )
    }

    fun buildReport(auto: Boolean): SavedReport {
        val rating = computeRating()
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        return SavedReport(
            id = UUID.randomUUID().toString(),
            savedAt = sdf.format(Date(clockMs())),
            type = if (auto) "AUTO" else "MANUAL",
            peakTemp = "%.1f".format(peakTemp ?: 0.0),
            peakCurr = "%.3f".format(peakCurrent),
            rating = rating.label
        )
    }

    private fun processGas(rawInput: Int): Pair<Int, String> {
        val raw = rawInput.coerceIn(0, BatshieldConstants.GAS_ADC_MAX)
        val now = clockMs()
        if (gasFirstSeenMs == null) {
            gasFirstSeenMs = now
        }
        val warming = (now - gasFirstSeenMs!!) < BatshieldConstants.GAS_WARMUP_SEC * 1000L
        gasSaturated = raw >= BatshieldConstants.GAS_SATURATION_THRESHOLD

        // Firmware v6.9 already averages ten samples; pass value through directly.
        gasFiltered = raw
        gasRawLast = raw

        val state = if (warming) {
            gasAlertApp = false
            "WARMING"
        } else {
            if (raw >= BatshieldConstants.GAS_WARN_LEVEL) {
                gasAlertApp = true
            } else if (gasAlertApp && raw <= BatshieldConstants.GAS_CLEAR_LEVEL) {
                gasAlertApp = false
            }
            when {
                gasSaturated -> {
                    gasAlertApp = true
                    "SATURATED"
                }
                gasAlertApp -> "ALERT"
                raw >= BatshieldConstants.GAS_ELEVATED_LEVEL -> "ELEVATED"
                else -> "CLEAN"
            }
        }
        gasState = state
        return gasFiltered to state
    }

    private fun countActiveTriggers(d: TelemetryReading, p: BatteryProfile): Int {
        val conditions = listOf(
            d.tempC >= BatshieldConstants.TEMP_CRIT_C,
            d.tempC >= BatshieldConstants.TEMP_WARN_C,
            d.rot >= BatshieldConstants.ROT_WARN_C_PER_S,
            d.mq2Alert,
            d.fsrSat,
            d.currentNormA >= BatshieldConstants.CURR_OVERCURRENT_A,
            d.zeroErr,
            d.voltageV > 0.1 && (d.voltageV < p.low || d.voltageV > p.overcharge)
        )
        return conditions.count { it }
    }

    private fun computeConditionScore(d: TelemetryReading, p: BatteryProfile): ConditionSummary {
        var score = 100
        val factors = mutableListOf<String>()
        val v = d.voltageV
        if (v > 0.1) {
            if (v < p.critical || v > p.overcharge) {
                score -= 35
                factors.add("V-crit")
            } else if (v < p.low) {
                score -= 18
                factors.add("V-low")
            }
        } else {
            score -= 10
            factors.add("V-none")
        }
        if (d.tempC >= BatshieldConstants.TEMP_CRIT_C) {
            score -= 25
            factors.add("T-crit")
        } else if (d.tempC >= BatshieldConstants.TEMP_WARN_C) {
            score -= 12
            factors.add("T-high")
        }
        if (d.rot >= BatshieldConstants.ROT_WARN_C_PER_S) {
            score -= 15
            factors.add("RoT")
        }
        if (d.currentNormA >= BatshieldConstants.CURR_OVERCURRENT_A) {
            score -= 20
            factors.add("OC")
        }
        if (d.mq2Alert) {
            score -= 20
            factors.add("Gas")
        }
        if (d.fsrSat) {
            score -= 15
            factors.add("FSR")
        }
        if (d.zeroErr || d.fault) {
            score -= 20
            factors.add("Fault")
        }
        val clamped = score.coerceIn(0, 100)
        return when {
            clamped >= 80 -> ConditionSummary(
                score = clamped,
                statusLabel = "OPTIMAL — NOMINAL",
                tone = StatusTone.NORMAL,
                factorsText = "Factors: " + (factors.joinToString(", ").ifEmpty { "All nominal" })
            )
            clamped >= 50 -> ConditionSummary(
                score = clamped,
                statusLabel = "STRESSED — CAUTION",
                tone = StatusTone.WARNING,
                factorsText = "Factors: " + factors.joinToString(", ")
            )
            else -> ConditionSummary(
                score = clamped,
                statusLabel = "CRITICAL — CUTOFF RISK",
                tone = StatusTone.CRITICAL,
                factorsText = "Factors: " + factors.joinToString(", ")
            )
        }
    }

    private fun computeRating(): RatingResult {
        val pt = peakTemp ?: Double.NEGATIVE_INFINITY
        return when {
            cutoffEvents > 0 || warningEvents >= 5 || pt >= BatshieldConstants.TEMP_CRIT_C ->
                RatingResult("DEGRADED", StatusTone.CRITICAL)
            warningEvents > 0 || pt >= BatshieldConstants.TEMP_WARN_C ->
                RatingResult("WATCH", StatusTone.WARNING)
            else ->
                RatingResult("GOOD", StatusTone.NORMAL)
        }
    }

    private fun JSONObject.optDoubleSafe(key: String, fallback: Double): Double {
        if (!has(key) || isNull(key)) return fallback
        val v = optDouble(key, fallback)
        return if (v.isFinite()) v else fallback
    }

    private fun JSONObject.optIntSafe(key: String, fallback: Int): Int {
        if (!has(key) || isNull(key)) return fallback
        return runCatching {
            val d = optDouble(key, Double.NaN)
            if (d.isFinite()) d.toInt() else fallback
        }.getOrDefault(fallback)
    }

    data class EngineSnapshot(
        val latest: TelemetryReading,
        val history: List<HistorySample>,
        val chargeSeconds: Int,
        val warningEvents: Int,
        val cutoffEvents: Int,
        val peakTemp: Double?,
        val peakCurrent: Double,
        val minVolt: Double?,
        val maxVolt: Double?,
        val buzzerFireCount: Int,
        val activeTriggers: Int,
        val buzzerWouldSound: Boolean,
        val ledStates: LedStates,
        val activeFaultMessages: List<String>,
        val faultBannerTone: StatusTone,
        val condition: ConditionSummary,
        val rating: RatingResult,
        val packetsReceived: Long,
        val parseErrors: Long
    )
}
