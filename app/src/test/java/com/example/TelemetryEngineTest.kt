package com.example

import com.example.data.BatshieldConstants
import com.example.data.DEFAULT_BATTERY_PROFILES
import com.example.data.ProfileValidationResult
import com.example.data.TelemetryEngine
import com.example.data.validateBatteryProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TelemetryEngineTest {

    @Test
    fun gasWarmupHysteresisAndSaturation() {
        var nowMs = 100_000L
        val engine = TelemetryEngine(clockMs = { nowMs })
        val profile = DEFAULT_BATTERY_PROFILES.first()

        // First packet at t=0 -> WARMING, app alert suppressed
        val s1 = engine.ingestJsonLine("""{"mq2Raw": 450, "mq2Alert": false, "voltageV": 12.2, "tempC": 25.0}""", profile)!!
        assertEquals("WARMING", s1.latest.mq2State)
        assertFalse(s1.latest.mq2Alert)

        // Advance past 60s warmup -> >= 400 latches ALERT
        nowMs += BatshieldConstants.GAS_WARMUP_SEC * 1000L + 1000L
        val s2 = engine.ingestJsonLine("""{"mq2Raw": 420, "mq2Alert": false, "voltageV": 12.2, "tempC": 25.0}""", profile)!!
        assertEquals("ALERT", s2.latest.mq2State)
        assertTrue(s2.latest.mq2Alert)

        // Hysteresis: 380 stays latched (above GAS_CLEAR_LEVEL = 360)
        val s3 = engine.ingestJsonLine("""{"mq2Raw": 380, "mq2Alert": false, "voltageV": 12.2, "tempC": 25.0}""", profile)!!
        assertEquals("ALERT", s3.latest.mq2State)
        assertTrue(s3.latest.mq2Alert)

        // <= 360 clears alert (ELEVATED since >= 200)
        val s4 = engine.ingestJsonLine("""{"mq2Raw": 350, "mq2Alert": false, "voltageV": 12.2, "tempC": 25.0}""", profile)!!
        assertEquals("ELEVATED", s4.latest.mq2State)
        assertFalse(s4.latest.mq2Alert)

        // Saturation >= 3900
        val s5 = engine.ingestJsonLine("""{"mq2Raw": 3950, "mq2Alert": false, "voltageV": 12.2, "tempC": 25.0}""", profile)!!
        assertEquals("SATURATED", s5.latest.mq2State)
        assertTrue(s5.latest.mq2Alert)
    }

    @Test
    fun triggersBuzzerEdgeAndCutoffCounting() {
        val engine = TelemetryEngine(clockMs = { 0L })
        val profile = DEFAULT_BATTERY_PROFILES.first()

        // Normal packet: no triggers, no buzzer
        val s1 = engine.ingestJsonLine(
            """{"mode":"CHARGING","tempC":26.0,"rot":0.05,"mq2Raw":100,"voltageV":12.4,"currentA":0.10,"relayOn":true,"fault":false}""",
            profile
        )!!
        assertEquals(0, s1.activeTriggers)
        assertFalse(s1.buzzerWouldSound)
        assertEquals(0, s1.buzzerFireCount)

        // Fault packet: temp >= 32 (counts both crit and warn), rot >= 0.5, OC >= 0.20, overcharge
        val s2 = engine.ingestJsonLine(
            """{"mode":"CHARGING","tempC":33.0,"rot":0.7,"mq2Raw":100,"voltageV":15.5,"currentA":0.22,"relayOn":false,"fault":true}""",
            profile
        )!!
        assertTrue(s2.activeTriggers >= BatshieldConstants.BUZZER_MIN_TRIGGERS)
        assertTrue(s2.buzzerWouldSound)
        assertEquals(1, s2.buzzerFireCount)
        assertEquals(1, s2.warningEvents)
        // First drop from relayOn=true means wasRelayEnergized was true, so cutoffCount still 0
        assertEquals(0, s2.cutoffEvents)

        // Sustained relay off while charging increments cutoffCount, buzzer edge stays 1
        val s3 = engine.ingestJsonLine(
            """{"mode":"CHARGING","tempC":33.5,"rot":0.7,"mq2Raw":100,"voltageV":15.5,"currentA":0.22,"relayOn":false,"fault":true}""",
            profile
        )!!
        assertEquals(1, s3.buzzerFireCount)
        assertEquals(1, s3.cutoffEvents)
    }

    @Test
    fun profileValidationEnforcesVoltageOrderAndBounds() {
        val valid = validateBatteryProfile("Custom 12V", "12.8", "12.0", "11.5", "10.5", "15.0", "1")
        assertTrue(valid is ProfileValidationResult.Valid)

        val badOrder = validateBatteryProfile("Bad", "12.0", "12.5", "11.5", "10.5", "15.0", "1")
        assertTrue(badOrder is ProfileValidationResult.Invalid)

        val badCells = validateBatteryProfile("Bad Cells", "12.8", "12.0", "11.5", "10.5", "15.0", "30")
        assertTrue(badCells is ProfileValidationResult.Invalid)

        val emptyName = validateBatteryProfile("   ", "12.8", "12.0", "11.5", "10.5", "15.0", "1")
        assertTrue(emptyName is ProfileValidationResult.Invalid)
    }
}
