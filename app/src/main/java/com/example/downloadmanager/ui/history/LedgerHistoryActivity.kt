package com.example.downloadmanager.ui.history

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.example.downloadmanager.R
import com.example.downloadmanager.data.stats.SpeedTestHistoryStore
import com.example.downloadmanager.data.stats.SpeedTestRecord
import com.example.downloadmanager.databinding.ActivityLedgerHistoryBinding
import com.example.downloadmanager.domain.model.DownloadStatus
import com.example.downloadmanager.domain.model.DownloadTask
import com.example.downloadmanager.domain.repository.DownloadRepository
import com.example.downloadmanager.ui.common.TaskUi
import com.example.downloadmanager.ui.common.enableWorkshopEdgeToEdge
import com.example.downloadmanager.ui.detail.DownloadDetailActivity
import com.example.downloadmanager.util.FileNameUtils
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject

/** Download archive, speed archive, and the combined filtered history screen. */
@AndroidEntryPoint
class LedgerHistoryActivity : AppCompatActivity() {

    @Inject lateinit var repository: DownloadRepository
    @Inject lateinit var speedHistory: SpeedTestHistoryStore

    private lateinit var binding: ActivityLedgerHistoryBinding
    private var allTab = TAB_DOWNLOADS
    private var rangeDays: Int? = null
    private var statusFilter = STATUS_ALL
    private var query = ""
    private var tasks: List<DownloadTask> = emptyList()
    private var speedRecords: List<SpeedTestRecord> = emptyList()
    private val collapsedMonths = mutableSetOf<String>()
    private var collapsedMonthsInitialized = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableWorkshopEdgeToEdge()
        binding = ActivityLedgerHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { root, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            root.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        // 统一双 Tab 历史页：入口仅决定初始选中的 Tab（下载任务 / 测速记录）
        allTab = savedInstanceState?.getString(STATE_TAB)
            ?: when (intent.getStringExtra(EXTRA_MODE)) {
                MODE_SPEED, TAB_SPEED -> TAB_SPEED
                else -> TAB_DOWNLOADS
            }
        rangeDays = if (savedInstanceState?.containsKey(STATE_RANGE) == true) {
            savedInstanceState.getInt(STATE_RANGE).takeIf { it > 0 }
        } else 90
        statusFilter = savedInstanceState?.getString(STATE_STATUS) ?: STATUS_ALL
        query = savedInstanceState?.getString(STATE_QUERY).orEmpty()
        binding.historySearch.setText(query)
        binding.historyBack.setOnClickListener { finish() }
        binding.historyAction.setOnClickListener {
            binding.historySearch.requestFocus()
            val input = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            input.showSoftInput(binding.historySearch, InputMethodManager.SHOW_IMPLICIT)
        }
        binding.historyTrendDetail.setOnClickListener { showTrendDetails() }
        binding.historySearch.doAfterTextChanged { editable: Editable? ->
            query = editable?.toString()?.trim().orEmpty()
            renderResults()
        }
        lifecycleScope.launch {
            repository.observeTasks().collect {
                tasks = it
                renderResults()
            }
        }
        lifecycleScope.launch {
            speedHistory.records.collect {
                speedRecords = it
                renderResults()
            }
        }
        renderShell()
        renderResults()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_TAB, allTab)
        outState.putInt(STATE_RANGE, rangeDays ?: -1)
        outState.putString(STATE_STATUS, statusFilter)
        outState.putString(STATE_QUERY, query)
        super.onSaveInstanceState(outState)
    }

    private fun renderShell() {
        val speedScreen = isSpeedScreen()
        binding.historyAction.isVisible = true
        binding.historyAction.setImageResource(R.drawable.ic_search)
        binding.historyAction.contentDescription = "搜索历史"
        binding.historyTabs.isVisible = true
        binding.historySearch.isVisible = true
        binding.historySearch.hint = if (allTab == TAB_SPEED) "搜索测速记录…" else "搜索文件名…"
        binding.historySummary.isVisible = true
        binding.historyLatestSpeedCard.isVisible = speedScreen
        binding.historyTrendCard.isVisible = speedScreen
        binding.historyStatusChips.isVisible = !speedScreen
        binding.historyFilterRow.isVisible = true
        binding.historySectionTitle.isVisible = true
        binding.historyControls.orientation = if (speedScreen) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        binding.historySearch.layoutParams = (binding.historySearch.layoutParams as LinearLayout.LayoutParams).apply {
            width = if (speedScreen) LinearLayout.LayoutParams.MATCH_PARENT else 0
            weight = if (speedScreen) 0f else 1f
        }
        binding.historyFilterRow.layoutParams = (binding.historyFilterRow.layoutParams as LinearLayout.LayoutParams).apply {
            width = LinearLayout.LayoutParams.WRAP_CONTENT
            height = LinearLayout.LayoutParams.WRAP_CONTENT
            topMargin = if (speedScreen) dp(10) else 0
            marginStart = if (speedScreen) 0 else dp(10)
        }
        binding.historySectionFlourish.isVisible = speedScreen
        binding.historySectionRule.isVisible = speedScreen
        binding.historySpeedChart.setHistoryStyle(isNightMode())
        renderTabs()
        renderRangeButton()
        renderStatusChips()
    }

    private fun renderResults() {
        if (!::binding.isInitialized) return
        renderShell()
        if (isSpeedScreen()) {
            val filtered = speedRecords.filter { withinRange(it.timestamp) && (query.isBlank() || speedSearchText(it).contains(query, true)) }
            val recent = filtered.firstOrNull()
            binding.historyLatestSpeedCard.isVisible = recent != null
            binding.historyTrendCard.isVisible = filtered.size > 1
            recent?.let {
                binding.historyLatestValue.text = getString(R.string.stats_speed_compact, it.downloadMbps)
                binding.historyLatestLatency.text = latestMetric("延迟", if (it.latencyMs > 0L) "${it.latencyMs} ms" else "—")
                binding.historyLatestDownloaded.text = latestMetric("下载", String.format(Locale.getDefault(), "%.1f Mb/s", it.downloadMbps))
                binding.historyLatestTime.text = "◷  ${formatDateTime(it.timestamp)}"
                binding.historyLatestUpload.text = latestMetric("上传", "—")
            }
            val trend = filtered.take(7).asReversed()
            binding.historySpeedChart.setData(trend.map { it.downloadMbps })
            binding.historyTrendMetric.text = if (trend.isEmpty()) "" else {
                val average = trend.map { it.downloadMbps }.average()
                "最近 ${trend.size} 次平均 ${String.format(Locale.getDefault(), "%.1f Mb/s", average)}"
            }
            renderSummary(
                listOf(
                    "${filtered.size}" to "测速次数",
                    speedAverage(filtered).let { if (it > 0f) String.format(Locale.getDefault(), "%.1f Mb/s", it) else "—" } to "平均下载",
                    speedPeak(filtered).let { if (it > 0f) String.format(Locale.getDefault(), "%.1f Mb/s", it) else "—" } to "最高下载"
                )
            )
            renderSpeedRows(filtered)
            binding.historySectionLabel.text = "历史记录"
            moveSpeedTrendToBottom()
            return
        }

        val scoped = tasks.asSequence()
            .filter { withinRange(it.createdAt) }
            .filter { query.isBlank() || it.fileName.contains(query, true) }
            .sortedByDescending { it.createdAt }
            .toList()
        val filtered = scoped.filter { matchesStatus(it.status) }
        val completedBytes = scoped.filter { it.status == DownloadStatus.COMPLETED }.sumOf { it.downloadedBytes.coerceAtLeast(0L) }
        val completedCount = scoped.count { it.status == DownloadStatus.COMPLETED }
        val failedCount = scoped.count { it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED }
        renderSummary(
            listOf(
                FileNameUtils.formatBytes(completedBytes) to "下载总量",
                completedCount.toString() to "完成任务",
                failedCount.toString() to "失败任务"
            )
        )
        renderDownloadRows(filtered)
        binding.historySectionLabel.text = "下载任务 · ${filtered.size}"
    }

    private fun renderTabs() {
        binding.historyTabs.removeAllViews()
        listOf(TAB_DOWNLOADS to "下载任务", TAB_SPEED to "测速记录").forEach { (tab, title) ->
            val selected = tab == allTab
            val view = TextView(this).apply {
                text = title
                gravity = Gravity.CENTER
                textSize = 12f
                typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(if (selected) color(R.color.alchemy_ink) else pageSubtitleColor())
                background = if (selected) ContextCompat.getDrawable(context, R.drawable.bg_value_plate) else null
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    allTab = tab
                    statusFilter = STATUS_ALL
                    renderResults()
                }
            }
            binding.historyTabs.addView(view)
        }
    }

    private fun renderRangeButton() {
        binding.historyFilterRow.removeAllViews()
        val label = when (rangeDays) {
            7 -> "近 7 天"
            30 -> "近 30 天"
            90 -> "近 90 天"
            else -> "全部时间"
        }
        val button = makeChip("日期范围 · $label  ▾", selected = true).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36))
            setOnClickListener { chooseRange() }
        }
        binding.historyFilterRow.addView(button)
    }

    private fun renderStatusChips() {
        binding.historyStatusChips.removeAllViews()
        if (isSpeedScreen()) return
        listOf(
            STATUS_ALL to "全部", STATUS_COMPLETED to "成功", STATUS_FAILED to "失败", STATUS_ACTIVE to "进行中"
        ).forEachIndexed { index, (key, label) ->
            val chip = makeChip(label, key == statusFilter).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f).apply {
                    if (index > 0) marginStart = dp(6)
                }
                setOnClickListener {
                    statusFilter = key
                    renderResults()
                }
            }
            binding.historyStatusChips.addView(chip)
        }
    }

    private fun renderSummary(metrics: List<Pair<String, String>>) {
        binding.historySummary.removeAllViews()
        binding.historySummary.background = ContextCompat.getDrawable(this, R.drawable.bg_history_frame)
        metrics.forEachIndexed { index, (value, caption) ->
            if (index > 0) {
                binding.historySummary.addView(View(this).apply {
                    setBackgroundColor(0x557A593A)
                    layoutParams = LinearLayout.LayoutParams(dp(1), dp(34))
                })
            }
            val column = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, dp(62), 1f)
            }
            val valueText = TextView(this).apply {
                text = value
                gravity = Gravity.CENTER
                setTextColor(pageTitleColor())
                textSize = 14f
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                maxLines = 1
            }
            column.addView(valueText)
            column.addView(TextView(this).apply {
                text = caption
                gravity = Gravity.CENTER
                setTextColor(pageSubtitleColor())
                textSize = 10f
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(3)
                }
            })
            binding.historySummary.addView(column)
        }
    }

    private fun renderDownloadRows(filtered: List<DownloadTask>) {
        binding.historyList.removeAllViews()
        binding.historyList.isVisible = filtered.isNotEmpty()
        binding.historyEmpty.isVisible = filtered.isEmpty()
        binding.historyEmpty.text = if (query.isNotBlank()) "没有匹配的下载记录" else "暂无下载记录"
        if (filtered.isEmpty()) return

        val monthFormat = SimpleDateFormat("yyyy年 M月", Locale.CHINA)
        val groups = filtered.groupBy { monthFormat.format(Date(it.createdAt)) }
        if (!collapsedMonthsInitialized && groups.isNotEmpty()) {
            collapsedMonths.addAll(groups.keys.drop(1))
            collapsedMonthsInitialized = true
        }
        groups.forEach { (month, entries) ->
            val collapsed = month in collapsedMonths
            addMonthHeader(month, entries.size, collapsed)
            if (collapsed) return@forEach
            entries.forEachIndexed { index, task ->
                binding.historyList.addView(downloadRow(task))
                if (index != entries.lastIndex) binding.historyList.addView(divider())
            }
        }
    }

    private fun renderSpeedRows(filtered: List<SpeedTestRecord>) {
        binding.historyList.removeAllViews()
        binding.historyList.isVisible = filtered.isNotEmpty()
        binding.historyEmpty.isVisible = filtered.isEmpty()
        binding.historyEmpty.text = if (query.isNotBlank()) "没有匹配的测速记录" else "还没有测速记录"
        filtered.forEachIndexed { index, record ->
            binding.historyList.addView(speedRow(record))
            if (index != filtered.lastIndex) binding.historyList.addView(divider())
        }
    }

    private fun addMonthHeader(month: String, count: Int, collapsed: Boolean) {
        binding.historyList.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(5))
            isClickable = true
            isFocusable = true
            addView(TextView(context).apply {
                text = "$month  ($count)"
                setTextColor(pageTitleColor())
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            })
            addView(ImageView(context).apply {
                setImageResource(R.drawable.bg_section_flourish)
                layoutParams = LinearLayout.LayoutParams(dp(14), dp(10)).apply { marginStart = dp(6) }
            })
            addView(View(context).apply {
                background = ContextCompat.getDrawable(context, R.drawable.bg_section_rule)
                layoutParams = LinearLayout.LayoutParams(0, dp(1), 1f).apply { marginStart = dp(8) }
            })
            addView(TextView(context).apply {
                text = if (collapsed) "›" else "⌃"
                setTextColor(pageSubtitleColor())
                textSize = 18f
                setPadding(dp(6), 0, 0, 0)
            })
            setOnClickListener {
                if (collapsed) collapsedMonths.remove(month) else collapsedMonths.add(month)
                renderResults()
            }
        })
    }

    private fun downloadRow(task: DownloadTask): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(3), dp(8), dp(3), dp(8))
            isClickable = true
            isFocusable = true
            setOnClickListener { startActivity(DownloadDetailActivity.intent(context, task.id)) }
        }
        val iconWell = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = ContextCompat.getDrawable(context, R.drawable.bg_history_file_well)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        }
        iconWell.addView(ImageView(this).apply {
            setImageResource(TaskUi.fileTypeIconRes(TaskUi.fileTypeOf(task.fileName)))
            imageTintList = android.content.res.ColorStateList.valueOf(attrColor(R.attr.albIconTint))
            layoutParams = LinearLayout.LayoutParams(dp(23), dp(23))
            contentDescription = null
        })
        row.addView(iconWell)
        val textColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(9) }
        }
        textColumn.addView(TextView(this).apply {
            text = task.fileName
            setTextColor(pageTitleColor())
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        val bytes = task.downloadedBytes.coerceAtLeast(0L).takeIf { it > 0L } ?: task.totalBytes.coerceAtLeast(0L)
        textColumn.addView(TextView(this).apply {
            text = "${FileNameUtils.formatBytes(bytes)}  ·  ${formatDownloadTime(task.completedAt ?: task.createdAt)}"
            setTextColor(pageSubtitleColor())
            textSize = 10f
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) }
        })
        row.addView(textColumn)
        row.addView(statusPill(task))
        return row
    }

    private fun statusPill(task: DownloadTask): TextView {
        val label = getString(TaskUi.statusLabelRes(task.status))
        val statusColor = statusDisplayColor(task.status)
        return TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(statusColor)
            textSize = 10f
            background = roundedDrawable(withAlpha(statusColor, 30), 18, withAlpha(statusColor, 210))
            setPadding(dp(9), dp(4), dp(9), dp(4))
        }
    }

    private fun speedRow(record: SpeedTestRecord): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(3), dp(10), dp(3), dp(10))
            isClickable = true
            isFocusable = true
            contentDescription = "测速记录 ${formatDateTime(record.timestamp)}，下载 ${String.format(Locale.getDefault(), "%.1f Mb/s", record.downloadMbps)}"
            setOnClickListener { showSpeedRecord(record) }
        }
        row.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_speed_gauge)
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
            contentDescription = null
        })
        val details = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(10) }
        }
        details.addView(TextView(this).apply {
            text = "下载  ${String.format(Locale.getDefault(), "%.1f Mb/s", record.downloadMbps)}"
            setTextColor(pageTitleColor())
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
        })
        details.addView(TextView(this).apply {
            text = "${formatDateTime(record.timestamp)}  ·  延迟 ${if (record.latencyMs > 0L) "${record.latencyMs} ms" else "—"}  ·  上传 —"
            setTextColor(pageSubtitleColor())
            textSize = 10f
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) }
        })
        row.addView(details)
        row.addView(TextView(this).apply {
            text = "›"
            setTextColor(attrColor(R.attr.albIconTint))
            textSize = 22f
            setPadding(dp(8), 0, dp(3), 0)
        })
        return row
    }

    private fun latestMetric(label: String, value: String): CharSequence {
        val text = SpannableString("$label\n$value")
        val breakAt = label.length + 1
        text.setSpan(RelativeSizeSpan(0.82f), 0, label.length, 0)
        text.setSpan(ForegroundColorSpan(pageSubtitleColor()), 0, label.length, 0)
        text.setSpan(RelativeSizeSpan(1.08f), breakAt, text.length, 0)
        return text
    }

    private fun showSpeedRecord(record: SpeedTestRecord) {
        val speed = String.format(Locale.getDefault(), "%.1f Mb/s", record.downloadMbps)
        val latency = if (record.latencyMs > 0L) "${record.latencyMs} ms" else "—"
        MaterialAlertDialogBuilder(this)
            .setTitle("测速记录")
            .setMessage("${formatDateTime(record.timestamp)}\n\n下载速度  $speed\n延迟  $latency\n上传速度  —")
            .setPositiveButton("关闭", null)
            .show()
    }

    private fun showTrendDetails() {
        val records = speedRecords
            .filter { withinRange(it.timestamp) && (query.isBlank() || speedSearchText(it).contains(query, true)) }
            .take(7)
            .asReversed()
        if (records.size < 2) return
        val chart = com.example.downloadmanager.ui.detail.SpeedChartView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(150))
            setHistoryStyle(isNightMode())
            setData(records.map { it.downloadMbps })
        }
        val average = records.map { it.downloadMbps }.average()
        val message = TextView(this).apply {
            text = "最近 ${records.size} 次   ·   平均 ${String.format(Locale.getDefault(), "%.1f Mb/s", average)}\n最高 ${String.format(Locale.getDefault(), "%.1f Mb/s", records.maxOf { it.downloadMbps })}"
            setTextColor(pageSubtitleColor())
            textSize = 12f
            setPadding(dp(4), dp(10), dp(4), 0)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(chart)
            addView(message)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("测速趋势")
            .setView(content)
            .setPositiveButton("关闭", null)
            .show()
    }

    private fun divider(): View = View(this).apply {
        setBackgroundColor(0x3D9A754F)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
    }

    private fun makeChip(label: String, selected: Boolean): TextView = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        textSize = 11f
        typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        setTextColor(if (selected) color(R.color.alchemy_ink) else pageTitleColor())
        background = ContextCompat.getDrawable(context, if (selected) R.drawable.bg_value_plate else R.drawable.bg_search_field)
        setPadding(dp(11), 0, dp(11), 0)
        isClickable = true
        isFocusable = true
    }

    private fun chooseRange() {
        val values = arrayOf("全部时间", "近 7 天", "近 30 天", "近 90 天")
        val selected = when (rangeDays) { 7 -> 1; 30 -> 2; 90 -> 3; else -> 0 }
        MaterialAlertDialogBuilder(this)
            .setTitle("筛选日期范围")
            .setSingleChoiceItems(values, selected) { dialog, which ->
                rangeDays = when (which) { 1 -> 7; 2 -> 30; 3 -> 90; else -> null }
                dialog.dismiss()
                renderResults()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun withinRange(timestamp: Long): Boolean {
        val days = rangeDays ?: return true
        val cutoff = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -days) }.timeInMillis
        return timestamp >= cutoff
    }

    private fun matchesStatus(status: DownloadStatus): Boolean = when (statusFilter) {
        STATUS_COMPLETED -> status == DownloadStatus.COMPLETED
        STATUS_FAILED -> status == DownloadStatus.FAILED || status == DownloadStatus.CANCELLED
        STATUS_ACTIVE -> status in setOf(DownloadStatus.PENDING, DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING, DownloadStatus.PAUSED)
        else -> true
    }

    private fun isSpeedScreen(): Boolean = allTab == TAB_SPEED

    private fun speedSearchText(record: SpeedTestRecord): String =
        "${formatDateTime(record.timestamp)} ${record.downloadMbps} ${record.latencyMs}"

    private fun speedAverage(records: List<SpeedTestRecord>): Float =
        if (records.isEmpty()) 0f else records.map { it.downloadMbps }.average().toFloat()

    private fun speedPeak(records: List<SpeedTestRecord>): Float = records.maxOfOrNull { it.downloadMbps } ?: 0f

    private fun formatDateTime(timestamp: Long): String {
        val now = Calendar.getInstance()
        val record = Calendar.getInstance().apply { timeInMillis = timestamp }
        val sameDay = now.get(Calendar.YEAR) == record.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) == record.get(Calendar.DAY_OF_YEAR)
        if (sameDay) return "今天 ${SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(timestamp))}"
        now.add(Calendar.DAY_OF_YEAR, -1)
        val yesterday = now.get(Calendar.YEAR) == record.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) == record.get(Calendar.DAY_OF_YEAR)
        return if (yesterday) "昨天 ${SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(timestamp))}"
        else SimpleDateFormat("MM月dd日 HH:mm", Locale.CHINA).format(Date(timestamp))
    }

    private fun formatDownloadTime(timestamp: Long): String =
        SimpleDateFormat("MM月dd日 HH:mm", Locale.CHINA).format(Date(timestamp))

    private fun rangeLabel(): String = when (rangeDays) {
        7 -> "近 7 天"
        30 -> "近 30 天"
        90 -> "近 90 天"
        else -> "全部"
    }

    private fun moveSpeedTrendToBottom() {
        val body = binding.historyBody
        if (binding.historyTrendCard.parent === body) body.removeView(binding.historyTrendCard)
        body.addView(binding.historyTrendCard)
    }

    private fun roundedDrawable(fill: Int, radiusDp: Int, stroke: Int = 0x557D5C3B): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radiusDp).toFloat()
        setColor(fill)
        setStroke(dp(1), stroke)
    }

    private fun statusDisplayColor(status: DownloadStatus): Int = when (status) {
        DownloadStatus.COMPLETED -> com.google.android.material.color.MaterialColors.getColor(
            window.decorView, com.google.android.material.R.attr.colorSecondary
        )
        DownloadStatus.FAILED -> color(if (isNightMode()) R.color.status_failed_bright else R.color.status_failed)
        DownloadStatus.CANCELLED -> color(if (isNightMode()) R.color.status_cancelled_bright else R.color.status_cancelled)
        else -> color(if (isNightMode()) TaskUi.statusColorBrightRes(status) else TaskUi.statusColorRes(status))
    }

    private fun pageTitleColor(): Int = attrColor(R.attr.albPageTitle)

    private fun pageSubtitleColor(): Int = attrColor(R.attr.albPageSubtitle)

    private fun attrColor(attribute: Int): Int {
        val typedValue = android.util.TypedValue()
        theme.resolveAttribute(attribute, typedValue, true)
        return if (typedValue.resourceId != 0) color(typedValue.resourceId) else typedValue.data
    }

    private fun isNightMode(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun withAlpha(color: Int, alpha: Int): Int = android.graphics.Color.argb(
        alpha.coerceIn(0, 255),
        android.graphics.Color.red(color),
        android.graphics.Color.green(color),
        android.graphics.Color.blue(color)
    )

    private fun color(res: Int, alpha: Int = 255): Int = ContextCompat.getColor(this, res).let { base ->
        if (alpha == 255) base else android.graphics.Color.argb(alpha, android.graphics.Color.red(base), android.graphics.Color.green(base), android.graphics.Color.blue(base))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        // 入口模式：仅决定统一历史页的初始 Tab（下载任务 / 测速记录）
        const val MODE_DOWNLOADS = "downloads"
        const val MODE_SPEED = "speed"
        const val MODE_ALL = "all"
        private const val EXTRA_MODE = "ledger_mode"
        private const val STATE_TAB = "ledger_tab"
        private const val STATE_RANGE = "ledger_range"
        private const val STATE_STATUS = "ledger_status"
        private const val STATE_QUERY = "ledger_query"
        const val TAB_DOWNLOADS = "downloads"
        const val TAB_SPEED = "speed"
        private const val STATUS_ALL = "all"
        private const val STATUS_COMPLETED = "completed"
        private const val STATUS_FAILED = "failed"
        private const val STATUS_ACTIVE = "active"

        fun intent(context: Context, mode: String): Intent =
            Intent(context, LedgerHistoryActivity::class.java).putExtra(EXTRA_MODE, mode)
    }
}
