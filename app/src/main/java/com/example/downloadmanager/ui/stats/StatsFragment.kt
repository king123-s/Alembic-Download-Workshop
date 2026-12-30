package com.example.downloadmanager.ui.stats

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.downloadmanager.databinding.FragmentStatsBinding
import com.example.downloadmanager.util.FileNameUtils
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

/**
 * 统计页：累计/今日下载量、平均/峰值速度、任务计数与成功率、每日下载量趋势、文件类型容量占比。
 * 全部来自真实下载事件与真实速度采样，不使用写死的假数据。
 */
@AndroidEntryPoint
class StatsFragment : Fragment() {

    private var _binding: FragmentStatsBinding? = null
    private val binding get() = _binding!!
    private val viewModel: StatsViewModel by viewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentStatsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.range7Button.setOnClickListener { viewModel.setRange(7) }
        binding.range30Button.setOnClickListener { viewModel.setRange(30) }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { render(it) }
            }
        }
    }

    private fun render(state: StatsUiState) {
        binding.todayValue.text = FileNameUtils.formatBytes(state.todayBytes)
        binding.cumulativeValue.text = FileNameUtils.formatBytes(state.cumulativeBytes)
        binding.averageValue.text = FileNameUtils.formatSpeed(state.averageBps).ifEmpty { "--" }
        binding.peakValue.text = FileNameUtils.formatSpeed(state.peakBps).ifEmpty { "--" }

        binding.totalTasksValue.text = state.totalTasks.toString()
        binding.completedTasksValue.text = state.completedTasks.toString()
        binding.failedTasksValue.text = state.failedTasks.toString()
        binding.successRateBar.progress = state.successRate
        binding.successRateValue.text = "${state.successRate}%"

        renderDays(state.days)
        renderTypes(state.types)
    }

    private fun renderDays(days: List<DayStat>) {
        val maxBytes = days.maxOfOrNull { it.bytes } ?: 0L
        binding.daysContainer.removeAllViews()
        days.forEach { day ->
            val row = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(6), 0, dp(6))
            }
            val label = TextView(requireContext()).apply {
                text = "${day.label}   ${FileNameUtils.formatBytes(day.bytes)}"
                textSize = 13f
            }
            val bar = ProgressBar(requireContext(), null, android.R.attr.progressBarStyleHorizontal).apply {
                this.max = 1000
                progress = if (maxBytes > 0L) (day.bytes * 1000 / maxBytes).toInt() else 0
                isIndeterminate = false
            }
            row.addView(label)
            row.addView(bar)
            binding.daysContainer.addView(row)
        }
        binding.daysContainer.isVisible = days.isNotEmpty()
    }

    private fun renderTypes(types: List<TypeStat>) {
        val maxBytes = types.maxOfOrNull { it.bytes } ?: 0L
        binding.typesContainer.removeAllViews()
        types.forEach { type ->
            val row = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(4), 0, dp(4))
            }
            val label = TextView(requireContext()).apply {
                text = "${type.label}   ${FileNameUtils.formatBytes(type.bytes)}"
                textSize = 12f
            }
            val bar = ProgressBar(requireContext(), null, android.R.attr.progressBarStyleHorizontal).apply {
                this.max = 1000
                progress = if (maxBytes > 0L) (type.bytes * 1000 / maxBytes).toInt() else 0
                isIndeterminate = false
            }
            row.addView(label)
            row.addView(bar)
            binding.typesContainer.addView(row)
        }
        binding.typeHeader.isVisible = types.isNotEmpty()
        binding.typesContainer.isVisible = types.isNotEmpty()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
