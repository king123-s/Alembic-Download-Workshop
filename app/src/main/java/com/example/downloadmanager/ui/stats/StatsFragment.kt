package com.example.downloadmanager.ui.stats

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.downloadmanager.R
import com.example.downloadmanager.databinding.FragmentStatsBinding
import com.example.downloadmanager.ui.common.DownloadBarChartView
import com.example.downloadmanager.ui.history.LedgerHistoryActivity
import com.example.downloadmanager.ui.history.LedgerHistoryActivity.Companion.MODE_DOWNLOADS
import com.example.downloadmanager.ui.history.LedgerHistoryActivity.Companion.MODE_SPEED
import com.example.downloadmanager.ui.history.LedgerHistoryActivity.Companion.MODE_ALL
import com.example.downloadmanager.data.stats.SpeedTestHistoryStore
import com.example.downloadmanager.util.FileNameUtils
import com.example.downloadmanager.util.SpeedTester
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 统计页：紧凑网络仪表、下载总览、任务完成率和可交互下载趋势。
 * 下载统计与测速历史均来自真实事件，不使用写死数据。
 */
@AndroidEntryPoint
class StatsFragment : Fragment() {

    private var _binding: FragmentStatsBinding? = null
    private val binding get() = _binding!!
    private val viewModel: StatsViewModel by viewModels()
    private var speedTestJob: Job? = null

    @Inject lateinit var speedHistory: SpeedTestHistoryStore

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentStatsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.range7Button.isCheckable = true
        binding.range30Button.isCheckable = true
        binding.range90Button.isCheckable = true
        binding.range7Button.setOnClickListener { viewModel.setRange(7) }
        binding.range30Button.setOnClickListener { viewModel.setRange(30) }
        binding.range90Button.setOnClickListener { viewModel.setRange(90) }
        binding.speedStart.setOnClickListener {
            if (speedTestJob?.isActive == true) cancelSpeedTest() else startSpeedTest()
        }
        binding.speedHistoryButton.setOnClickListener { openHistory(MODE_SPEED) }
        binding.downloadHistoryButton.setOnClickListener { openHistory(MODE_DOWNLOADS) }
        binding.allHistoryButton.setOnClickListener { openHistory(MODE_ALL) }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { render(it) }
            }
        }
    }

    private fun render(state: StatsUiState) {
        binding.cumulativeValue.text = FileNameUtils.formatBytes(state.cumulativeBytes)
        binding.todayValue.text = FileNameUtils.formatBytes(state.todayBytes)
        binding.weekValue.text = FileNameUtils.formatBytes(state.weekBytes)
        binding.monthValue.text = FileNameUtils.formatBytes(state.monthBytes)
        binding.totalTasksValue.text = state.totalTasks.toString()
        binding.averageValue.text = FileNameUtils.formatSpeed(state.averageBps).ifEmpty { "--" }
        binding.peakValue.text = FileNameUtils.formatSpeed(state.peakBps).ifEmpty { "--" }

        binding.completedTasksValue.text = state.completedTasks.toString()
        binding.failedTasksValue.text = state.failedTasks.toString()
        binding.successRateBar.progress = state.successRate
        binding.successRateValue.text = "${state.successRate}%"
        binding.successGauge.setPercent(state.successRate)
        binding.range7Button.isChecked = state.range == 7
        binding.range30Button.isChecked = state.range == 30
        binding.range90Button.isChecked = state.range == 90

        state.latestSpeedTest?.let { test ->
            binding.speedGauge.setSpeed(test.downloadMbps)
            binding.recentSpeedValue.text = getString(R.string.stats_speed_compact, test.downloadMbps)
            binding.recentUploadValue.text = "上传  —"
            binding.latencyValue.text = if (test.latencyMs > 0L) getString(R.string.stats_latency_value, test.latencyMs) else "—"
            binding.speedStatus.text = getString(R.string.stats_last_speed_test, android.text.format.DateFormat.format("MM-dd HH:mm", test.timestamp))
        } ?: run {
            binding.recentSpeedValue.text = getString(R.string.stats_speed_empty)
            binding.latencyValue.text = "—"
            binding.speedStatus.setText(R.string.stats_speed_test_limit)
        }

        renderDays(state.days)
    }

    private fun renderDays(days: List<DayStat>) {
        val entries = days.map { DownloadBarChartView.BarEntry(it.label, it.bytes) }
        binding.barChart.onBarSelected = { index ->
            showDayDetail(days, index)
        }
        binding.barChart.setData(entries)
        if (days.isNotEmpty()) {
            binding.barChart.setSelectedIndex(days.lastIndex)
            showDayDetail(days, days.lastIndex)
        } else {
            binding.dayDetailText.text = getString(R.string.stats_no_download)
        }
    }

    private fun showDayDetail(days: List<DayStat>, index: Int) {
        val day = days.getOrNull(index) ?: return
        binding.dayDetailText.text = if (day.bytes > 0L) {
            "${day.label}   ${FileNameUtils.formatBytes(day.bytes)}"
        } else {
            "${day.label}   ${getString(R.string.stats_no_download)}"
        }
    }

    private fun startSpeedTest() {
        if (speedTestJob?.isActive == true) return
        val gauge = binding.speedGauge
        val status = binding.speedStatus
        val button = binding.speedStart
        gauge.setFlowAnimating(true)
        gauge.setSpeed(0f)
        status.setText(R.string.stats_speed_test_running)
        button.isEnabled = true
        button.setText(R.string.stats_speed_test_cancel)

        speedTestJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val result = SpeedTester().run { sample -> gauge.setSpeed(sample) }
                gauge.setSpeed(result.downloadMbps)
                speedHistory.record(result.downloadMbps, result.latencyMs)
                binding.recentSpeedValue.text = getString(R.string.stats_speed_compact, result.downloadMbps)
                binding.recentUploadValue.text = "上传  —"
                binding.latencyValue.text = if (result.latencyMs > 0L) getString(R.string.stats_latency_value, result.latencyMs) else "—"
                status.text = getString(R.string.stats_speed_test_result, result.downloadMbps)
            } catch (cancelled: CancellationException) {
                _binding?.speedStatus?.setText(R.string.stats_speed_test_cancelled)
                throw cancelled
            } catch (error: Exception) {
                status.text = getString(R.string.stats_speed_test_failed, error.message ?: "测速服务器无法访问")
            } finally {
                _binding?.speedGauge?.setFlowAnimating(false)
                _binding?.speedStart?.apply {
                    isEnabled = true
                    setText(R.string.stats_speed_test_start)
                }
            }
        }
    }

    private fun cancelSpeedTest() {
        speedTestJob?.cancel()
    }

    private fun openHistory(mode: String) {
        startActivity(LedgerHistoryActivity.intent(requireContext(), mode))
    }

    override fun onDestroyView() {
        speedTestJob?.cancel()
        speedTestJob = null
        super.onDestroyView()
        _binding = null
    }
}
