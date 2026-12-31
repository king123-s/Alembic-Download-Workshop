package com.example.downloadmanager.ui.stats

import android.os.Bundle
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.downloadmanager.R
import com.example.downloadmanager.databinding.FragmentStatsBinding
import com.example.downloadmanager.ui.common.BrassProgressView
import com.example.downloadmanager.ui.common.DownloadBarChartView
import com.example.downloadmanager.util.FileNameUtils
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

/**
 * 统计页（炼金仪表盘）：累计成功下载主指标、今日/任务/成功率辅助指标、
 * 平均/峰值速度、可点击的任务状态卡片、可交互下载趋势柱状图、文件类型药水占比。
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
        binding.range7Button.isCheckable = true
        binding.range30Button.isCheckable = true
        binding.range90Button.isCheckable = true
        binding.range7Button.setOnClickListener { viewModel.setRange(7) }
        binding.range30Button.setOnClickListener { viewModel.setRange(30) }
        binding.range90Button.setOnClickListener { viewModel.setRange(90) }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { render(it) }
            }
        }
    }

    private fun render(state: StatsUiState) {
        binding.cumulativeValue.text = FileNameUtils.formatBytes(state.cumulativeBytes)
        binding.todayValue.text = FileNameUtils.formatBytes(state.todayBytes)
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

        renderDays(state.days)
        renderTypes(state.types)
    }

    private fun renderDays(days: List<DayStat>) {
        val entries = days.map { DownloadBarChartView.BarEntry(it.label, it.bytes) }
        binding.barChart.setData(entries)
        binding.barChart.onBarSelected = { index ->
            val day = days.getOrNull(index)
            binding.dayDetailText.text = if (day != null && day.bytes > 0L) {
                "${day.label}   ${FileNameUtils.formatBytes(day.bytes)}"
            } else {
                "${day?.label ?: ""}   无下载"
            }
        }
    }

    private fun renderTypes(types: List<TypeStat>) {
        val total = types.sumOf { it.bytes }
        binding.typesContainer.removeAllViews()
        types.forEach { type ->
            val share = if (total > 0L) (type.bytes * 100f / total) else 0f
            val color = ContextCompat.getColor(requireContext(), typeColorRes(type.type))

            val row = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(6), 0, dp(6))
            }

            val top = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            val label = TextView(requireContext()).apply {
                text = "${type.label}  ·  ${FileNameUtils.formatBytes(type.bytes)}"
                setTextColor(ContextCompat.getColor(context, R.color.alchemy_text))
                textSize = 13f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val pct = TextView(requireContext()).apply {
                text = "${share.toInt()}%"
                setTextColor(ContextCompat.getColor(context, R.color.alchemy_brass_pale))
                textSize = 13f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
            top.addView(label)
            top.addView(pct)

            val bar = BrassProgressView(requireContext()).apply {
                setFillColor(color)
                setProgress(share.toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(8)
                ).apply { topMargin = dp(4) }
            }

            row.addView(top)
            row.addView(bar)
            binding.typesContainer.addView(row)
        }
        binding.typeHeader.isVisible = types.isNotEmpty()
        binding.typePanel.isVisible = types.isNotEmpty()
        binding.typesContainer.isVisible = types.isNotEmpty()
    }

    private fun typeColorRes(type: String): Int = when (type) {
        "VIDEO" -> R.color.file_type_video
        "AUDIO" -> R.color.file_type_audio
        "IMAGE" -> R.color.file_type_image
        "ARCHIVE" -> R.color.file_type_archive
        "DOCUMENT" -> R.color.file_type_document
        else -> R.color.file_type_generic
    }

    private fun attrColor(attr: Int): Int {
        val tv = TypedValue()
        requireContext().theme.resolveAttribute(attr, tv, true)
        return tv.data
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
