package com.example.downloadmanager.ui.history

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.view.Gravity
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
    private var tasks: List<DownloadTask> = emptyList()
    private var speedRecords: List<SpeedTestRecord> = emptyList()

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
        binding.historySearch.setText(query)
        binding.historyBack.setOnClickListener { finish() }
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
        binding.historyTitle.text = when (mode) {
            MODE_SPEED -> "测速历史"
            MODE_ALL -> "全部历史"
            else -> "下载历史"
        }
        binding.historySubtitle.text = when (mode) {
            MODE_SPEED -> "NETWORK TEST"
            MODE_ALL -> "ARCHIVE"
            else -> "DOWNLOAD LOG"
        }
        binding.historyTabs.isVisible = mode == MODE_ALL
        binding.historyLatestSpeedCard.isVisible = mode == MODE_SPEED || (mode == MODE_ALL && allTab == TAB_SPEED)
        binding.historyTrendCard.isVisible = mode == MODE_SPEED || (mode == MODE_ALL && allTab == TAB_SPEED)
        binding.historyStatusChips.isVisible = mode == MODE_DOWNLOADS || (mode == MODE_ALL && allTab == TAB_DOWNLOADS)
        binding.historySearch.visibility = View.VISIBLE
        binding.historySearch.hint = if (mode == MODE_SPEED || allTab == TAB_SPEED) "搜索测速记录" else "搜索文件名…"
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
                binding.historyLatestTime.text = formatDateTime(it.timestamp)
                binding.historyLatestUpload.text = "上传  —"
            }
            binding.historySpeedChart.setData(filtered.take(12).asReversed().map { it.downloadMbps })
            renderSummary(
                listOf(
                    "${filtered.size}" to "测速次数",
                    speedAverage(filtered).let { if (it > 0f) String.format(Locale.getDefault(), "%.1f Mb/s", it) else "—" } to "平均下载",
                    speedPeak(filtered).let { if (it > 0f) String.format(Locale.getDefault(), "%.1f Mb/s", it) else "—" } to "最高下载"
                )
            )
            renderSpeedRows(filtered)
            binding.historySectionTitle.text = "历史记录 · ${filtered.size} 次"
            return
        }

        val filtered = tasks.asSequence()
            .filter { withinRange(it.createdAt) }
            .filter { matchesStatus(it.status) }
            .filter { query.isBlank() || it.fileName.contains(query, true) }
            .sortedByDescending { it.createdAt }
            .toList()
        val completedBytes = filtered.filter { it.status == DownloadStatus.COMPLETED }.sumOf { it.downloadedBytes.coerceAtLeast(0L) }
        val completedCount = filtered.count { it.status == DownloadStatus.COMPLETED }
        val failedCount = filtered.count { it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED }
        renderSummary(
            listOf(
                FileNameUtils.formatBytes(completedBytes) to "下载总量",
                completedCount.toString() to "完成任务",
                failedCount.toString() to "失败任务"
            )
        )
        renderDownloadRows(filtered)
        binding.historySectionTitle.text = if (mode == MODE_ALL) "下载任务 · ${filtered.size}" else "下载档案 · ${filtered.size}"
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
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            column.addView(TextView(this).apply {
                text = value
                gravity = Gravity.CENTER
                setTextColor(color(R.color.alchemy_text_title))
                textSize = 14f
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                maxLines = 1
            })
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
        groups.forEach { (month, entries) ->
            addMonthHeader("$month  (${entries.size})")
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

    private fun addMonthHeader(title: String) {
        binding.historyList.addView(TextView(this).apply {
            text = title
            setTextColor(color(R.color.alchemy_brass_pale))
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(4), dp(10), dp(4), dp(7))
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
            text = "${FileNameUtils.formatBytes(bytes)}  ·  ${formatDateTime(task.completedAt ?: task.createdAt)}"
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

    private fun formatDateTime(timestamp: Long): String = SimpleDateFormat("MM月dd日 HH:mm", Locale.CHINA).format(Date(timestamp))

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
