package com.example.downloadmanager.ui.detail

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.example.downloadmanager.ui.common.notice
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.downloadmanager.R
import com.example.downloadmanager.databinding.ActivityDownloadDetailBinding
import com.example.downloadmanager.domain.model.DownloadStatus
import com.example.downloadmanager.domain.model.EngineMode
import com.example.downloadmanager.domain.model.SchedulerMode
import com.example.downloadmanager.domain.model.TaskPriority
import com.example.downloadmanager.ui.common.TaskUi
import com.example.downloadmanager.ui.common.UiEvent
import com.example.downloadmanager.ui.common.enableWorkshopEdgeToEdge
import com.example.downloadmanager.util.FileNameUtils
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 下载详情页：展示真实任务信息、进度、速度、平均速度、剩余时间与（单连接引擎下的）高级调度信息。
 */
@AndroidEntryPoint
class DownloadDetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDownloadDetailBinding
    private val viewModel: DownloadDetailViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableWorkshopEdgeToEdge()
        binding = ActivityDownloadDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyWindowInsets()

        val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L)
        viewModel.start(taskId)

        setupActions()
        observe()
    }

    private fun applyWindowInsets() {
        val root = binding.root
        val top = root.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(0, top + bars.top, 0, bars.bottom)
            insets
        }
    }

    private fun setupActions() {
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.pauseButton.setOnClickListener { viewModel.pause() }
        binding.resumeButton.setOnClickListener { viewModel.resume() }
        binding.cancelButton.setOnClickListener { viewModel.cancel() }
        binding.retryButton.setOnClickListener { viewModel.retry() }
        binding.deleteButton.setOnClickListener {
            viewModel.delete()
            finish()
        }
        binding.priorityHighButton.setOnClickListener { selectPriority(TaskPriority.HIGH) }
        binding.priorityNormalButton.setOnClickListener { selectPriority(TaskPriority.NORMAL) }
        binding.priorityLowButton.setOnClickListener { selectPriority(TaskPriority.LOW) }
        binding.immediateDownloadButton.setOnClickListener { viewModel.immediateDownload() }
        binding.advancedHeader.setOnClickListener {
            binding.advancedContainer.isVisible = !binding.advancedContainer.isVisible
        }
    }

    /** 点选优先级：先即时刷新三个分段按钮的选中态，再提交到 ViewModel */
    private fun selectPriority(priority: TaskPriority) {
        binding.priorityHighButton.isChecked = priority == TaskPriority.HIGH
        binding.priorityNormalButton.isChecked = priority == TaskPriority.NORMAL
        binding.priorityLowButton.isChecked = priority == TaskPriority.LOW
        viewModel.setPriority(priority)
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.uiState.collect { render(it) } }
                launch {
                    viewModel.events.collect { event ->
                        if (event is UiEvent.ShowMessage) {
                            binding.root.notice(event.message)
                        }
                    }
                }
            }
        }
    }

    private fun render(state: DetailUiState) {
        val task = state.task ?: return

        binding.fileNameValueText.text = task.fileName
        binding.statusText.text = getString(TaskUi.statusLabelRes(task.status))
        binding.statusText.setTextColor(getColor(TaskUi.statusColorRes(task.status)))

        // 药剂瓶 + 黄铜管道：液面 = 进度，液体色 = 文件类型药水色
        val typeColor = ContextCompat.getColor(this, TaskUi.fileTypeColorRes(TaskUi.fileTypeOf(task.fileName)))
        val progress = task.progress.coerceIn(0, 100)
        binding.detailBottle.setLiquidColor(typeColor)
        binding.detailBottle.setProgress(progress)
        binding.detailBottle.setActive(task.status == DownloadStatus.DOWNLOADING)
        binding.detailBottle.setCompleted(task.status == DownloadStatus.COMPLETED)

        val indeterminate = task.totalBytes <= 0L && task.status == DownloadStatus.DOWNLOADING
        binding.progressBar.setFillColor(typeColor)
        binding.progressBar.setIndeterminate(indeterminate)
        if (!indeterminate) binding.progressBar.setProgress(progress)

        binding.percentText.text = when {
            task.totalBytes > 0L -> "${task.progress.coerceIn(0, 100)}%"
            task.status == DownloadStatus.COMPLETED -> "100%"
            else -> "--"
        }

        // 分段覆盖图（仅多连接模式且有真实 Chunk 数据时展示）
        val showCoverage = state.isMultiRange && task.totalBytes > 0L
        binding.segmentedProgress.isVisible = showCoverage
        if (showCoverage) {
            binding.segmentedProgress.setChunks(task.totalBytes, state.chunks)
        }

        binding.speedValueText.text = FileNameUtils.formatSpeed(state.speedBps).ifEmpty { "--" }
        binding.avgSpeedValueText.text = FileNameUtils.formatSpeed(state.averageBps).ifEmpty { "--" }
        binding.peakSpeedValueText.text = FileNameUtils.formatSpeed(task.peakSpeedBps).ifEmpty { "--" }
        binding.sizeValueText.text = FileNameUtils.formatSizeProgress(task.downloadedBytes, task.totalBytes)
        val remaining = if (task.totalBytes > 0L) (task.totalBytes - task.downloadedBytes).coerceAtLeast(0L) else 0L
        val eta = TaskUi.formatEta(state.speedBps, remaining)
        binding.etaValueText.text = if (eta.isNotEmpty()) "剩余 $eta" else getString(R.string.eta_unknown)

        binding.pathValueText.text = if (task.status == DownloadStatus.COMPLETED) task.filePath else task.tempFilePath

        // 文件信息：下载地址 + 时间属性 + SHA-256
        binding.urlValueText.text = getString(R.string.detail_url_value, task.url)
        binding.createdAtValueText.text = getString(R.string.detail_add_time_value, formatTime(task.createdAt))
        binding.startedAtValueText.text = getString(
            R.string.detail_start_time_value,
            task.startedAt?.let { formatTime(it) } ?: getString(R.string.value_not_started)
        )
        binding.completedAtValueText.text = getString(
            R.string.detail_complete_time_value,
            task.completedAt?.let { formatTime(it) } ?: getString(R.string.value_not_completed)
        )
        binding.activeTimeValueText.text = getString(R.string.detail_duration_value, formatActiveTime(task.activeTimeMs))
        val sha = task.checksumSha256
        binding.sha256ValueText.text = getString(
            R.string.detail_sha256_value,
            sha ?: getString(R.string.value_not_calculated)
        )
        binding.copySha256Button.isVisible = sha != null
        binding.urlValueText.setOnClickListener { copyText(task.url) }
        binding.copySha256Button.setOnClickListener { sha?.let { copyText(it) } }

        val showError = task.status == DownloadStatus.FAILED && !task.errorMessage.isNullOrBlank()
        binding.errorText.isVisible = showError
        if (showError) binding.errorText.text = getString(R.string.error_prefix, task.errorMessage)

        binding.pauseButton.isVisible = task.status == DownloadStatus.DOWNLOADING || task.status == DownloadStatus.QUEUED
        binding.resumeButton.isVisible = task.status == DownloadStatus.PAUSED
        binding.cancelButton.isVisible = task.status == DownloadStatus.DOWNLOADING ||
            task.status == DownloadStatus.QUEUED ||
            task.status == DownloadStatus.PAUSED ||
            task.status == DownloadStatus.PENDING
        binding.retryButton.isVisible = task.status == DownloadStatus.FAILED || task.status == DownloadStatus.CANCELLED

        // 优先级：仅排队/等待中的任务可改（运行中/已结束不变更）；高亮当前优先级
        val canChangePriority = task.status == DownloadStatus.QUEUED || task.status == DownloadStatus.PENDING
        binding.priorityHighButton.isEnabled = canChangePriority
        binding.priorityNormalButton.isEnabled = canChangePriority
        binding.priorityLowButton.isEnabled = canChangePriority
        binding.immediateDownloadButton.isEnabled = canChangePriority
        binding.priorityHighButton.isChecked = task.priority == TaskPriority.HIGH
        binding.priorityNormalButton.isChecked = task.priority == TaskPriority.NORMAL
        binding.priorityLowButton.isChecked = task.priority == TaskPriority.LOW

        // 高级信息：如实反映引擎真实状态
        if (task.engineMode == EngineMode.MULTI_RANGE) {
            binding.connCountValue.text = getString(R.string.conn_count_value, task.activeConnections, task.maxConnections)
            binding.strategyValue.text = when (task.schedulerMode) {
                SchedulerMode.HYBRID_SPEED -> getString(R.string.scheduler_mode_hybrid)
                SchedulerMode.IN_ORDER -> getString(R.string.scheduler_mode_in_order)
            }
            binding.segmentValue.text = getString(R.string.segment_count_value, task.segmentCount)
        } else {
            binding.connCountValue.text = getString(R.string.conn_count_single)
            binding.strategyValue.text = getString(R.string.strategy_single)
            binding.segmentValue.text = getString(R.string.segment_single, task.progress.coerceIn(0, 100))
        }
        binding.connSpeedValue.text = FileNameUtils.formatSpeed(state.speedBps).ifEmpty { "--" }
        binding.schedulerStateValue.text = getString(TaskUi.statusLabelRes(task.status))
        renderSegments(state.segments)
        binding.speedChart.setData(state.history)
    }

    private fun renderSegments(segments: List<SegmentUi>) {
        binding.segmentList.removeAllViews()
        if (segments.isEmpty()) {
            binding.segmentList.isVisible = false
            return
        }
        binding.segmentList.isVisible = true
        for (seg in segments) {
            binding.segmentList.addView(buildSegmentRow(seg))
        }
    }

    private fun buildSegmentRow(seg: SegmentUi): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }

        val title = TextView(this).apply {
            text = getString(R.string.segment_row_title, seg.index + 1)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(dp(84), LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = seg.percent
            layoutParams = LinearLayout.LayoutParams(0, dp(8), 1f)
        }
        val percent = TextView(this).apply {
            text = "${seg.percent}%"
            textSize = 12f
            gravity = android.view.Gravity.END
            layoutParams = LinearLayout.LayoutParams(dp(44), LinearLayout.LayoutParams.WRAP_CONTENT)
        }

        row.addView(title)
        row.addView(bar)
        row.addView(percent)
        return row
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)

    private fun copyText(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(getString(R.string.label_download_link), text))
        binding.root.notice(getString(R.string.copied_toast))
    }

    private fun formatTime(millis: Long?): String =
        millis?.let {
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(it))
        } ?: getString(R.string.value_unavailable)

    private fun formatActiveTime(activeTimeMs: Long): String =
        if (activeTimeMs > 0L) TaskUi.formatDuration(activeTimeMs / 1000L) else getString(R.string.value_not_calculated)

    companion object {
        private const val EXTRA_TASK_ID = "task_id"

        fun intent(context: Context, taskId: Long): Intent =
            Intent(context, DownloadDetailActivity::class.java).putExtra(EXTRA_TASK_ID, taskId)
    }
}