package com.example.downloadmanager.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.downloadmanager.data.stats.StatsSnapshot
import com.example.downloadmanager.data.stats.StatsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject

data class DayStat(val label: String, val bytes: Long)

data class TypeStat(val type: String, val label: String, val bytes: Long)

data class StatsUiState(
    val cumulativeBytes: Long = 0L,
    val todayBytes: Long = 0L,
    val peakBps: Long = 0L,
    val averageBps: Long = 0L,
    val totalTasks: Long = 0L,
    val completedTasks: Long = 0L,
    val failedTasks: Long = 0L,
    val days: List<DayStat> = emptyList(),
    val types: List<TypeStat> = emptyList(),
    val range: Int = 7
) {
    val successRate: Int get() =
        if (totalTasks > 0L) ((completedTasks * 100) / totalTasks).toInt().coerceIn(0, 100) else 0
}

@HiltViewModel
class StatsViewModel @Inject constructor(
    statsStore: StatsStore
) : ViewModel() {

    private val range = MutableStateFlow(7)

    val uiState: StateFlow<StatsUiState> = combine(statsStore.state, range) { snapshot, r ->
        snapshot.toUi(r)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatsUiState())

    fun setRange(days: Int) {
        range.value = days
    }

    private fun StatsSnapshot.toUi(rangeDays: Int): StatsUiState = StatsUiState(
        cumulativeBytes = cumulativeBytes,
        todayBytes = todayBytes,
        peakBps = peakBps,
        averageBps = averageBps,
        totalTasks = totalTasks,
        completedTasks = completedTasks,
        failedTasks = failedTasks,
        days = lastDays(daily, rangeDays),
        types = typeBreakdown(typeBytes),
        range = rangeDays
    )

    private fun lastDays(daily: Map<String, Long>, count: Int): List<DayStat> {
        val cal = Calendar.getInstance()
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val labelFmt = SimpleDateFormat("MM-dd", Locale.US)
        val result = ArrayList<DayStat>(count)
        repeat(count) {
            val key = fmt.format(cal.time)
            result.add(DayStat(labelFmt.format(cal.time), daily[key] ?: 0L))
            cal.add(Calendar.DAY_OF_YEAR, -1)
        }
        return result.reversed()
    }

    private fun typeBreakdown(typeBytes: Map<String, Long>): List<TypeStat> {
        val labels = mapOf(
            "VIDEO" to "视频", "AUDIO" to "音频", "IMAGE" to "图片",
            "ARCHIVE" to "压缩包", "DOCUMENT" to "文档", "OTHER" to "其他"
        )
        return typeBytes.entries
            .filter { it.value > 0L }
            .map { (k, v) -> TypeStat(k, labels[k] ?: k, v) }
            .sortedByDescending { it.bytes }
    }
}
