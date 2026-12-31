package com.example.downloadmanager.ui.history

import android.content.Context
import android.content.res.ColorStateList
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.view.View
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
    private var mode = MODE_DOWNLOADS
    private var allTab = TAB_DOWNLOADS
    private var rangeDays: Int? = null
    private var statusFilter = STATUS_ALL
    private var query = ""
    private var searchExpanded = false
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
        mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_DOWNLOADS
        allTab = savedInstanceState?.getString(STATE_TAB) ?: if (mode == MODE_SPEED) TAB_SPEED else TAB_DOWNLOADS
        rangeDays = if (savedInstanceState?.containsKey(STATE_RANGE) == true) {
            savedInstanceState.getInt(STATE_RANGE).takeIf { it > 0 }
        } else if (mode == MODE_ALL) 90 else null
        statusFilter = savedInstanceState?.getString(STATE_STATUS) ?: STATUS_ALL
        query = savedInstanceState?.getString(STATE_QUERY).orEmpty()
        searchExpanded = savedInstanceState?.getBoolean(STATE_SEARCH_EXPANDED) ?: query.isNotBlank()
        binding.historySearch.setText(query)
        binding.historyBack.setOnClickListener { finish() }
        binding.historyAction.setOnClickListener { onHeaderAction() }
        binding.historyAllFilter.setOnClickListener { chooseRange() }
        binding.historyTrendDetail.setOnClickListener { chooseRange() }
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
        outState.putBoolean(STATE_SEARCH_EXPANDED, searchExpanded)
        super.onSaveInstanceState(outState)
    }

    private fun renderShell() {
        binding.historyTitle.text = when (mode) {
            MODE_SPEED -> "测速历史"
            MODE_ALL -> "全部历史"
            else -> "下载历史"
        }
        val speedScreen = isSpeedScreen()
        binding.historyAction.setImageResource(if (mode == MODE_SPEED) R.drawable.ic_delete else R.drawable.ic_search)
        binding.historyAction.contentDescription = if (mode == MODE_SPEED) "清空测速历史" else "搜索历史"
        binding.historyTabs.isVisible = mode == MODE_ALL
        binding.historyLatestSpeedCard.isVisible = speedScreen
        binding.historyTrendCard.isVisible = speedScreen
        binding.historyStatusChips.isVisible = mode == MODE_DOWNLOADS || (mode == MODE_ALL && allTab == TAB_DOWNLOADS)
        binding.historyFilterRow.isVisible = mode == MODE_ALL
        binding.historySearch.isVisible = mode == MODE_ALL || (mode == MODE_DOWNLOADS && searchExpanded)
        binding.historySearch.hint = if (allTab == TAB_SPEED && mode == MODE_ALL) "搜索测速记录" else "搜索文件名…"
        binding.historySummary.isVisible = mode != MODE_SPEED
        binding.historyAllFilter.isVisible = mode == MODE_SPEED
        binding.historyAllFilter.text = "${rangeLabel()}  ▾"
        binding.historySectionTitle.isVisible = mode == MODE_ALL || mode == MODE_SPEED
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
                binding.historyLatestLatency.text = if (it.latencyMs > 0L) "延迟  ${it.latencyMs} ms" else "延迟  —"
                binding.historyLatestDownloaded.text = "下载  ${String.format(Locale.getDefault(), "%.1f Mb/s", it.downloadMbps)}"
                binding.historyLatestTime.text = formatDateTime(it.timestamp)
                binding.historyLatestUpload.text = "上传  —"
            }
            val trend = filtered.take(7).asReversed()
            binding.historySpeedChart.setData(trend.map { it.downloadMbps })
            binding.historyTrendMetric.text = if (trend.isEmpty()) "" else {
                val average = trend.map { it.downloadMbps }.average()
                "最近 ${trend.size} 次平均 ${String.format(Locale.getDefault(), "%.1f Mb/s", average)}"
            }
            if (mode == MODE_ALL) {
                renderSummary(
                    listOf(
                        "${filtered.size}" to "测速次数",
                        speedAverage(filtered).let { if (it > 0f) String.format(Locale.getDefault(), "%.1f Mb/s", it) else "—" } to "平均下载",
                        speedPeak(filtered).let { if (it > 0f) String.format(Locale.getDefault(), "%.1f Mb/s", it) else "—" } to "最高下载"
                    )
                )
            }
            renderSpeedRows(filtered)
            binding.historySectionLabel.text = "历史记录"
            binding.historySectionTitle.isVisible = true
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
        val metrics = if (mode == MODE_DOWNLOADS) {
            listOf(FileNameUtils.formatBytes(completedBytes) to "全部下载量", completedCount.toString() to "完成任务")
        } else {
            listOf(
                FileNameUtils.formatBytes(completedBytes) to "下载总量",
                completedCount.toString() to "完成任务",
                failedCount.toString() to "失败任务"
            )
        }
        renderSummary(metrics)
        renderDownloadRows(filtered)
        binding.historySectionLabel.text = if (mode == MODE_ALL) "下载任务 · ${filtered.size}" else ""
        binding.historySectionTitle.isVisible = mode == MODE_ALL
    }

    private fun renderTabs() {
        binding.historyTabs.removeAllViews()
        if (mode != MODE_ALL) return
        listOf(TAB_DOWNLOADS to "下载任务", TAB_SPEED to "测速记录").forEach { (tab, title) ->
            val selected = tab == allTab
            val view = TextView(this).apply {
                text = title
                gravity = Gravity.CENTER
                textSize = 12f
                typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(color(if (selected) R.color.alchemy_ink else R.color.alchemy_text_muted))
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
        val button = makeChip("日期范围  ·  $label  ▾", selected = false).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36))
            setOnClickListener { chooseRange() }
        }
        binding.historyFilterRow.addView(button)
        if (mode == MODE_ALL) {
            val scope = TextView(this).apply {
                text = if (allTab == TAB_SPEED) "测速记录" else "下载记录"
                textSize = 10f
                gravity = Gravity.CENTER_VERTICAL or Gravity.END
                setTextColor(color(R.color.alchemy_text_muted))
                layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f)
            }
            binding.historyFilterRow.addView(scope)
        }
    }

    private fun renderStatusChips() {
        binding.historyStatusChips.removeAllViews()
        if (mode == MODE_SPEED || (mode == MODE_ALL && allTab == TAB_SPEED)) return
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
        val downloadLandingCards = mode == MODE_DOWNLOADS
        binding.historySummary.background = if (downloadLandingCards) null else ContextCompat.getDrawable(this, R.drawable.bg_panel_forged)
        metrics.forEachIndexed { index, (value, caption) ->
            if (index > 0 && !downloadLandingCards) {
                binding.historySummary.addView(View(this).apply {
                    setBackgroundColor(0x557A593A)
                    layoutParams = LinearLayout.LayoutParams(dp(1), dp(34))
                })
            }
            val column = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, dp(66), 1f).apply {
                    if (downloadLandingCards && index > 0) marginStart = dp(8)
                }
                if (downloadLandingCards) {
                    background = ContextCompat.getDrawable(context, R.drawable.bg_metric_well)
                    setPadding(dp(6), dp(8), dp(6), dp(8))
                }
            }
            val valueText = TextView(this).apply {
                text = value
                gravity = Gravity.CENTER
                setTextColor(color(R.color.alchemy_text_title))
                textSize = 14f
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                maxLines = 1
            }
            if (downloadLandingCards) {
                val iconAndValue = LinearLayout(this).apply {
                    gravity = Gravity.CENTER
                    orientation = LinearLayout.HORIZONTAL
                }
                iconAndValue.addView(ImageView(this).apply {
                    setImageResource(if (caption == "全部下载量") R.drawable.ic_download else R.drawable.ic_checklist)
                    imageTintList = ColorStateList.valueOf(0xFF62C7EF.toInt())
                    layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
                    contentDescription = null
                })
                valueText.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(6)
                }
                iconAndValue.addView(valueText)
                column.addView(iconAndValue)
            } else {
                column.addView(valueText)
            }
            column.addView(TextView(this).apply {
                text = caption
                gravity = Gravity.CENTER
                setTextColor(color(R.color.alchemy_text_muted))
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
                setTextColor(color(R.color.alchemy_brass_pale))
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(TextView(context).apply {
                text = if (collapsed) "›" else "⌃"
                setTextColor(color(R.color.alchemy_text_muted))
                textSize = 18f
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
            background = roundedDrawable(color(TaskUi.fileTypeColorRes(TaskUi.fileTypeOf(task.fileName)), 90), 10)
            layoutParams = LinearLayout.LayoutParams(dp(39), dp(39))
        }
        iconWell.addView(ImageView(this).apply {
            setImageResource(TaskUi.fileTypeIconRes(TaskUi.fileTypeOf(task.fileName)))
            imageTintList = null
            layoutParams = LinearLayout.LayoutParams(dp(25), dp(25))
            contentDescription = null
        })
        row.addView(iconWell)
        val textColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(9) }
        }
        textColumn.addView(TextView(this).apply {
            text = task.fileName
            setTextColor(color(R.color.alchemy_text_title))
            textSize = 13f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        val bytes = task.downloadedBytes.coerceAtLeast(0L).takeIf { it > 0L } ?: task.totalBytes.coerceAtLeast(0L)
        textColumn.addView(TextView(this).apply {
            text = "${FileNameUtils.formatBytes(bytes)}  ·  ${formatDownloadTime(task.completedAt ?: task.createdAt)}"
            setTextColor(color(R.color.alchemy_text_muted))
            textSize = 10f
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) }
        })
        row.addView(textColumn)
        row.addView(statusPill(task))
        return row
    }

    private fun statusPill(task: DownloadTask): TextView {
        val label = getString(TaskUi.statusLabelRes(task.status))
        return TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(color(TaskUi.statusColorBrightRes(task.status)))
            textSize = 10f
            background = roundedDrawable(color(TaskUi.statusColorRes(task.status), 225), 18)
            setPadding(dp(9), dp(4), dp(9), dp(4))
        }
    }

    private fun speedRow(record: SpeedTestRecord): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(3), dp(9), dp(3), dp(9))
        }
        row.addView(TextView(this).apply {
            text = "▮▮▮"
            setTextColor(color(R.color.alchemy_brass_pale))
            textSize = 14f
        })
        val details = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(10) }
        }
        details.addView(TextView(this).apply {
            text = "下载  ${String.format(Locale.getDefault(), "%.1f Mb/s", record.downloadMbps)}"
            setTextColor(color(R.color.alchemy_text_title))
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
        })
        details.addView(TextView(this).apply {
            text = "${formatDateTime(record.timestamp)}  ·  延迟 ${if (record.latencyMs > 0L) "${record.latencyMs} ms" else "—"}  ·  上传 —"
            setTextColor(color(R.color.alchemy_text_muted))
            textSize = 10f
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) }
        })
        row.addView(details)
        row.addView(TextView(this).apply {
            text = "›"
            setTextColor(color(R.color.alchemy_brass_pale))
            textSize = 22f
            setPadding(dp(8), 0, dp(3), 0)
        })
        return row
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
        setTextColor(color(if (selected) R.color.alchemy_ink else R.color.alchemy_text_title))
        background = ContextCompat.getDrawable(context, if (selected) R.drawable.bg_value_plate else R.drawable.bg_settings_panel)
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

    private fun isSpeedScreen(): Boolean = mode == MODE_SPEED || (mode == MODE_ALL && allTab == TAB_SPEED)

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

    private fun onHeaderAction() {
        when (mode) {
            MODE_SPEED -> MaterialAlertDialogBuilder(this)
                .setTitle("清空测速历史")
                .setMessage("清空后将移除本机保存的测速记录。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空") { _, _ -> speedHistory.clear() }
                .show()
            MODE_DOWNLOADS -> {
                searchExpanded = !searchExpanded
                if (searchExpanded) {
                    binding.historySearch.isVisible = true
                    binding.historySearch.requestFocus()
                    (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)
                        ?.showSoftInput(binding.historySearch, InputMethodManager.SHOW_IMPLICIT)
                } else {
                    binding.historySearch.text?.clear()
                    binding.historySearch.clearFocus()
                    (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)
                        ?.hideSoftInputFromWindow(binding.historySearch.windowToken, 0)
                }
                renderResults()
            }
            else -> {
                binding.historySearch.isVisible = true
                binding.historySearch.requestFocus()
                (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)
                    ?.showSoftInput(binding.historySearch, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }

    private fun roundedDrawable(fill: Int, radiusDp: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radiusDp).toFloat()
        setColor(fill)
        setStroke(dp(1), 0x557D5C3B)
    }

    private fun color(res: Int, alpha: Int = 255): Int = ContextCompat.getColor(this, res).let { base ->
        if (alpha == 255) base else android.graphics.Color.argb(alpha, android.graphics.Color.red(base), android.graphics.Color.green(base), android.graphics.Color.blue(base))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val MODE_DOWNLOADS = "downloads"
        const val MODE_SPEED = "speed"
        const val MODE_ALL = "all"
        private const val EXTRA_MODE = "ledger_mode"
        private const val STATE_TAB = "ledger_tab"
        private const val STATE_RANGE = "ledger_range"
        private const val STATE_STATUS = "ledger_status"
        private const val STATE_QUERY = "ledger_query"
        private const val STATE_SEARCH_EXPANDED = "ledger_search_expanded"
        private const val TAB_DOWNLOADS = "downloads"
        private const val TAB_SPEED = "speed"
        private const val STATUS_ALL = "all"
        private const val STATUS_COMPLETED = "completed"
        private const val STATUS_FAILED = "failed"
        private const val STATUS_ACTIVE = "active"

        fun intent(context: Context, mode: String): Intent =
            Intent(context, LedgerHistoryActivity::class.java).putExtra(EXTRA_MODE, mode)
    }
}
