package com.example.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

class ReportsRepository(private val context: Context) {

    private val reportsFile: File
        get() = File(context.filesDir, "batshield_reports.json")

    private val profilesFile: File
        get() = File(context.filesDir, "batshield_profiles.json")

    suspend fun loadReports(): List<SavedReport> = withContext(Dispatchers.IO) {
        if (!reportsFile.exists()) return@withContext emptyList()
        runCatching {
            val raw = reportsFile.readText(Charsets.UTF_8)
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(
                        SavedReport(
                            id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                            savedAt = obj.optString("saved_at", ""),
                            type = obj.optString("type", "MANUAL"),
                            peakTemp = obj.optString("peak_temp", "0.0"),
                            peakCurr = obj.optString("peak_curr", "0.000"),
                            rating = obj.optString("rating", "GOOD")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun saveReports(reports: List<SavedReport>) = withContext(Dispatchers.IO) {
        val arr = JSONArray()
        for (r in reports) {
            arr.put(
                JSONObject().apply {
                    put("saved_at", r.savedAt)
                    put("type", r.type)
                    put("peak_temp", r.peakTemp)
                    put("peak_curr", r.peakCurr)
                    put("rating", r.rating)
                    put("id", r.id)
                }
            )
        }
        reportsFile.writeText(arr.toString(2), Charsets.UTF_8)
    }

    fun reportsToJson(reports: List<SavedReport>): String {
        val arr = JSONArray()
        for (r in reports) {
            arr.put(
                JSONObject().apply {
                    put("saved_at", r.savedAt)
                    put("type", r.type)
                    put("peak_temp", r.peakTemp)
                    put("peak_curr", r.peakCurr)
                    put("rating", r.rating)
                }
            )
        }
        return arr.toString(2)
    }

    fun reportsToCsv(reports: List<SavedReport>): String {
        val sb = StringBuilder()
        sb.appendLine("saved_at,type,peak_temp,peak_curr,rating")
        for (r in reports) {
            sb.appendLine(
                listOf(r.savedAt, r.type, r.peakTemp, r.peakCurr, r.rating)
                    .joinToString(",") { escapeCsv(it) }
            )
        }
        return sb.toString()
    }

    suspend fun writeToUri(uri: Uri, content: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val stream = context.contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("Could not open selected file for writing.")
            stream.use { it.write(content.toByteArray(Charsets.UTF_8)) }
        }
    }

    suspend fun loadProfiles(): Pair<List<BatteryProfile>, Int> = withContext(Dispatchers.IO) {
        if (!profilesFile.exists()) return@withContext DEFAULT_BATTERY_PROFILES to 0
        runCatching {
            val root = JSONObject(profilesFile.readText(Charsets.UTF_8))
            val arr = root.optJSONArray("profiles") ?: return@withContext DEFAULT_BATTERY_PROFILES to 0
            val profiles = buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(
                        BatteryProfile(
                            name = obj.optString("name", "Profile ${i + 1}"),
                            full = obj.optDouble("full", 12.70),
                            nominal = obj.optDouble("nominal", 11.90),
                            low = obj.optDouble("low", 11.50),
                            critical = obj.optDouble("critical", 10.50),
                            overcharge = obj.optDouble("overcharge", 15.00),
                            cells = obj.optInt("cells", 1)
                        )
                    )
                }
            }
            if (profiles.isEmpty()) DEFAULT_BATTERY_PROFILES to 0
            else profiles to root.optInt("activeIndex", 0).coerceIn(0, profiles.lastIndex)
        }.getOrDefault(DEFAULT_BATTERY_PROFILES to 0)
    }

    suspend fun saveProfiles(profiles: List<BatteryProfile>, activeIndex: Int) =
        withContext(Dispatchers.IO) {
            val arr = JSONArray()
            for (p in profiles) {
                arr.put(
                    JSONObject().apply {
                        put("name", p.name)
                        put("full", p.full)
                        put("nominal", p.nominal)
                        put("low", p.low)
                        put("critical", p.critical)
                        put("overcharge", p.overcharge)
                        put("cells", p.cells)
                    }
                )
            }
            val root = JSONObject().apply {
                put("activeIndex", activeIndex.coerceIn(0, (profiles.size - 1).coerceAtLeast(0)))
                put("profiles", arr)
            }
            profilesFile.writeText(root.toString(2), Charsets.UTF_8)
        }

    private fun escapeCsv(value: String): String {
        val needsQuotes = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
        return if (needsQuotes) "\"${value.replace("\"", "\"\"")}\"" else value
    }
}
