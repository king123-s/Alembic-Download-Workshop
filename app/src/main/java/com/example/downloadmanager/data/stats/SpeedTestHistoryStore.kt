package com.example.downloadmanager.data.stats

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/** A real completed network test; upload is intentionally absent because this app does not test uploads. */
data class SpeedTestRecord(
    val timestamp: Long,
    val downloadMbps: Float,
    val latencyMs: Long
)

@Singleton
class SpeedTestHistoryStore @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs = context.getSharedPreferences("speed_test_history", Context.MODE_PRIVATE)
    private val _records = MutableStateFlow(load())
    val records: StateFlow<List<SpeedTestRecord>> = _records.asStateFlow()

    @Synchronized
    fun record(downloadMbps: Float, latencyMs: Long) {
        if (!downloadMbps.isFinite() || downloadMbps <= 0f) return
        val next = (listOf(SpeedTestRecord(System.currentTimeMillis(), downloadMbps, latencyMs)) + _records.value)
            .take(MAX_RECORDS)
        _records.value = next
        persist(next)
    }

    @Synchronized
    fun clear() {
        _records.value = emptyList()
        prefs.edit().remove(KEY_RECORDS).apply()
    }

    private fun load(): List<SpeedTestRecord> = runCatching {
        val array = JSONArray(prefs.getString(KEY_RECORDS, "[]"))
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val timestamp = item.optLong("time", 0L)
            val speed = item.optDouble("down", 0.0).toFloat()
            val latency = item.optLong("latency", -1L)
            if (timestamp <= 0L || !speed.isFinite() || speed <= 0f) null
            else SpeedTestRecord(timestamp, speed, latency)
        }.sortedByDescending { it.timestamp }
    }.getOrDefault(emptyList())

    private fun persist(records: List<SpeedTestRecord>) {
        val array = JSONArray()
        records.forEach { record ->
            array.put(JSONObject().put("time", record.timestamp)
                .put("down", record.downloadMbps.toDouble())
                .put("latency", record.latencyMs))
        }
        prefs.edit().putString(KEY_RECORDS, array.toString()).apply()
    }

    private companion object {
        const val KEY_RECORDS = "records"
        const val MAX_RECORDS = 200
    }
}
