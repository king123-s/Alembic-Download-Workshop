package com.example.downloadmanager.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.downloadmanager.data.stats.SpeedTestHistoryStore
import com.example.downloadmanager.data.stats.SpeedTestRecord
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

data class StatsUiState(
    val cumulativeBytes: Long = 0L,
    val todayBytes: Long = 0L,
    val weekBytes: Long = 0L,
    val monthBytes: Long = 0L,
    val peakBps: Long = 0L,
    val averageBps: Long = 0L,
    val totalTasks: Long = 0L,
    val completedTasks: Long = 0L,
    val failedTasks: Long = 0L,
    val days: List<DayStat> = emptyList(),
    val range: Int = 7,
    val latestSpeedTest: SpeedTestRecord? = null
) {
    val successRate: Int get() =
        if (totalTasks > 0L) ((completedTasks * 100) / totalTasks).toInt().coerceIn(0, 100) else 0
}

@HiltViewModel
class StatsViewModel @Inject constructor(
    statsStore: StatsStore,
    speedHistory: SpeedTestHistoryStore
) : ViewModel() {

    private val range = MutableStateFlow(7)

    val uiState: StateFlow<StatsUiState> = combine(statsStore.state, speedHistory.records, range) { snapshot, tests, days ->
        snapshot.toUi(days).copy(latestSpeedTest = tests.firstOrNull())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatsUiState())

    fun setRange(days: Int) {
        range.value = days
    }

    private fun StatsSnapshot.toUi(rangeDays: Int): StatsUiState {
        val cal = Calendar.getInstance()
        val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        fun sumDays(count: Int): Long {
            val copy = cal.clone() as Calendar
            var sum = 0L
            repeat(count) {
                sum += daily[dayFormat.format(copy.time)] ?: 0L
                copy.add(Calendar.DAY_OF_YEAR, -1)
            }
            return sum
        }
        return StatsUiState(
            cumulativeBytes = cumulativeBytes,
            todayBytes = todayBytes,
            weekBytes = sumDays(7),
            monthBytes = sumDays(30),
            peakBps = peakBps,
            averageBps = averageBps,
            totalTasks = totalTasks,
            completedTasks = completedTasks,
            failedTasks = failedTasks,
            days = lastDays(daily, rangeDays),
            range = rangeDays
        )
    }

    private fun lastDays(daily: Map<String, Long>, count: Int): List<DayStat> {
        val cal = Calendar.getInstance()
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val labelFmt = SimpleDateFormat("EEE", Locale.CHINA)
        val result = ArrayList<DayStat>(count)
        repeat(count) {
            val key = fmt.format(cal.time)
            result.add(DayStat(labelFmt.format(cal.time), daily[key] ?: 0L))
            cal.add(Calendar.DAY_OF_YEAR, -1)
        }
        return result.reversed()
    }
}
