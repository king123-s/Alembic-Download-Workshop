package com.example.downloadmanager.ui.detail

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.webkit.MimeTypeMap
import androidx.appcompat.widget.PopupMenu
import com.example.downloadmanager.ui.common.notice
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.downloadmanager.R
import com.example.downloadmanager.data.disk.DiskSpaceChecker
import com.example.downloadmanager.databinding.ActivityDownloadDetailBinding
import com.example.downloadmanager.domain.model.ChunkStatus
import com.example.downloadmanager.domain.model.DownloadStatus
import com.example.downloadmanager.domain.model.DownloadTask
import com.example.downloadmanager.domain.model.EngineMode
import com.example.downloadmanager.domain.model.SchedulerMode
import com.example.downloadmanager.domain.model.StorageType
import com.example.downloadmanager.ui.common.TaskUi
import com.example.downloadmanager.ui.common.UiEvent
import com.example.downloadmanager.ui.common.enableWorkshopEdgeToEdge
import com.example.downloadmanager.ui.files.FileManagementActivity
import com.example.downloadmanager.util.FileNameUtils
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import java.io.File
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
    private var hasLoadedTask = false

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
        binding.mainActionButton.setOnClickListener {
            viewModel.uiState.value.task?.let(::performMainAction)
        }
        binding.copyLinkButton.setOnClickListener {
            viewModel.uiState.value.task?.let { copyText(getString(R.string.label_download_link), it.url) }
        }
        binding.copyPathButton.setOnClickListener {
            viewModel.uiState.value.task?.let { copyText(getString(R.string.detail_label_path), it.filePath) }
        }
        binding.copyUrlButton.setOnClickListener {
            viewModel.uiState.value.task?.let { copyText(getString(R.string.label_download_link), it.url) }
        }
        binding.copyDiagnosticButton.setOnClickListener { copyDiagnostic(viewModel.uiState.value) }
        binding.manageButton.setOnClickListener {
            viewModel.uiState.value.task?.let(::showManageMenu)
        }
        binding.advancedHeader.setOnClickListener {
            toggleAdvanced()
        }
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
        val task = state.task
        if (task == null) {
            if (hasLoadedTask) finish()
            return
        }
        hasLoadedTask = true

        binding.fileNameValueText.text = task.fileName
        val extension = task.fileName.substringAfterLast('.', missingDelimiterValue = "")
            .uppercase(Locale.getDefault())
            .ifBlank { getString(R.string.detail_file_type_generic) }
        val sizeLabel = if (task.totalBytes > 0L) {
            DiskSpaceChecker.formatBytes(task.totalBytes)
        } else {
            getString(R.string.size_unknown)
        }
        binding.fileTypeMetaText.text = getString(R.string.detail_file_meta_format, extension, sizeLabel)
        binding.statusText.text = getString(TaskUi.statusLabelRes(task.status))
        binding.statusText.setTextColor(getColor(TaskUi.statusColorBrightRes(task.status)))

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
        binding.segmentSummaryText.isVisible = showCoverage
        binding.segmentLegendText.isVisible = showCoverage
        if (showCoverage) {
            binding.segmentedProgress.setChunks(task.totalBytes, state.chunks)
            val done = state.chunks.count { it.status == ChunkStatus.COMPLETED }
            val active = state.chunks.count { it.status == ChunkStatus.RUNNING }
            val failed = state.chunks.count { it.status == ChunkStatus.FAILED }
            binding.segmentSummaryText.text = getString(R.string.segment_summary_format, done, active, failed)
            renderSegmentLegend()
        }

        binding.speedValueText.text = FileNameUtils.formatSpeed(state.speedBps).ifEmpty { "--" }
        binding.avgSpeedValueText.text = FileNameUtils.formatSpeed(state.averageBps).ifEmpty { "--" }
        binding.peakSpeedValueText.text = FileNameUtils.formatSpeed(task.peakSpeedBps).ifEmpty { "--" }
        binding.sizeValueText.text = FileNameUtils.formatSizeProgress(task.downloadedBytes, task.totalBytes)
        val remaining = if (task.totalBytes > 0L) (task.totalBytes - task.downloadedBytes).coerceAtLeast(0L) else 0L
        val eta = TaskUi.formatEta(state.speedBps, remaining)
        binding.etaValueText.text = when {
            task.status == DownloadStatus.PAUSED -> getString(R.string.detail_eta_paused)
            task.status == DownloadStatus.COMPLETED -> getString(R.string.detail_eta_completed)
            task.status == DownloadStatus.FAILED || task.status == DownloadStatus.CANCELLED -> getString(R.string.detail_eta_failed)
            eta.isNotEmpty() -> getString(R.string.detail_eta_remaining, eta)
            else -> getString(R.string.eta_unknown)
        }

        binding.pathValueText.text = task.filePath
        binding.urlValueText.text = task.url
        binding.createdAtValueText.text = formatTime(task.createdAt)
        binding.startedAtValueText.text = task.startedAt?.let(::formatTime) ?: getString(R.string.value_not_started)
        binding.completedAtValueText.text = task.completedAt?.let(::formatTime) ?: getString(R.string.value_not_completed)
        binding.activeTimeValueText.text = formatActiveTime(task.activeTimeMs)

        val sha = task.checksumSha256
        binding.sha256ValueText.text = sha ?: getString(R.string.value_not_calculated)
        binding.copySha256Button.isVisible = !sha.isNullOrBlank()
        binding.copySha256Button.setOnClickListener {
            sha?.let { copyText(getString(R.string.label_sha256), it) }
        }

        val showError = task.status in setOf(DownloadStatus.FAILED, DownloadStatus.CANCELLED) &&
            !task.errorMessage.isNullOrBlank()
        binding.errorText.isVisible = showError
        if (showError) binding.errorText.text = getString(R.string.error_prefix, task.errorMessage)

        renderMainAction(task)

        binding.rangeSupportValueText.text = getString(
            if (task.supportsRange) R.string.range_support_yes else R.string.range_support_no
        )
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
        val retryCount = state.chunks.sumOf { it.retryCount }
        binding.retryCountValueText.text = if (state.chunks.isEmpty()) {
            getString(R.string.retry_count_unavailable)
        } else {
            getString(R.string.retry_count_format, retryCount)
        }
        binding.connSpeedValue.text = FileNameUtils.formatSpeed(state.speedBps).ifEmpty { "--" }
        binding.schedulerStateValue.text = getString(TaskUi.statusLabelRes(task.status))
        binding.etagValueText.text = task.etag?.takeIf { it.isNotBlank() } ?: getString(R.string.value_not_provided)
        binding.diskSpaceValueText.text = diskSpaceLabel(task)
        val chunkError = state.chunks
            .filter { !it.lastErrorCode.isNullOrBlank() }
            .maxByOrNull { it.retryCount }
        binding.recentErrorValueText.text = when {
            !task.errorMessage.isNullOrBlank() -> task.errorMessage
            chunkError != null -> getString(
                R.string.chunk_error_format,
                chunkError.chunkIndex + 1,
                chunkError.lastErrorCode
            )
            else -> getString(R.string.no_chunk_error)
        }
        renderSegments(state.segments)
        binding.speedChart.setData(state.history)
    }

    private fun renderMainAction(task: DownloadTask) {
        val (label, icon) = when (task.status) {
            DownloadStatus.PENDING -> R.string.action_cancel_waiting to R.drawable.ic_close
            DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> R.string.action_pause_download to R.drawable.ic_pause
            DownloadStatus.PAUSED -> R.string.action_resume_download to R.drawable.ic_play
            DownloadStatus.FAILED, DownloadStatus.CANCELLED -> R.string.action_retry_download to R.drawable.ic_refresh
            DownloadStatus.COMPLETED -> R.string.action_open_file to R.drawable.ic_open
        }
        binding.mainActionButton.setText(label)
        binding.mainActionButton.setIconResource(icon)
    }

    private fun performMainAction(task: DownloadTask) {
        when (task.status) {
            DownloadStatus.PENDING -> viewModel.cancel()
            DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> viewModel.pause()
            DownloadStatus.PAUSED -> viewModel.resume()
            DownloadStatus.FAILED, DownloadStatus.CANCELLED -> viewModel.retry()
            DownloadStatus.COMPLETED -> openFile(task)
        }
    }

    private fun toggleAdvanced() {
        val expanded = !binding.advancedContainer.isVisible
        binding.advancedContainer.isVisible = expanded
        binding.advancedHeader.isActivated = expanded
        binding.advancedChevron.animate()
            .rotation(if (expanded) 180f else 0f)
            .setDuration(180L)
            .start()
    }

    private fun renderSegmentLegend() {
        val label = getString(R.string.segment_legend)
        val styled = SpannableString(label)
        val colors = listOf(
            ContextCompat.getColor(this, R.color.alchemy_potion),
            ContextCompat.getColor(this, R.color.alchemy_arcane_violet),
            ContextCompat.getColor(this, R.color.alchemy_elixir_gold),
            ContextCompat.getColor(this, R.color.alchemy_seal_bright),
            ContextCompat.getColor(this, R.color.alchemy_text_muted)
        )
        var start = 0
        for (color in colors) {
            val bullet = label.indexOf('●', start)
            if (bullet < 0) break
            styled.setSpan(ForegroundColorSpan(color), bullet, bullet + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            start = bullet + 1
        }
        binding.segmentLegendText.text = styled
    }

    private fun diskSpaceLabel(task: DownloadTask): String {
        if (task.storageType == StorageType.SAF) return getString(R.string.disk_space_system_managed)
        val available = File(task.filePath).parentFile?.usableSpace ?: 0L
        return if (available > 0L) {
            getString(R.string.disk_space_available, DiskSpaceChecker.formatBytes(available))
        } else {
            getString(R.string.disk_space_unavailable)
        }
    }

    private fun showManageMenu(task: DownloadTask) {
        val menu = PopupMenu(
            ContextThemeWrapper(this, R.style.ThemeOverlay_Alembic_Popup),
            binding.manageButton
        )
        menu.menu.add(0, MENU_FILE_MANAGER, 0, getString(R.string.action_open_file_manager))
        if (task.status in setOf(
                DownloadStatus.PENDING,
                DownloadStatus.QUEUED,
                DownloadStatus.DOWNLOADING,
                DownloadStatus.PAUSED
            )
        ) {
            menu.menu.add(0, MENU_CANCEL_TASK, 1, getString(R.string.action_cancel_download))
        }
        menu.menu.add(0, MENU_CLEAN_TASK, 2, getString(R.string.action_cleanup_task))
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_FILE_MANAGER -> startActivity(FileManagementActivity.intent(this))
                MENU_CANCEL_TASK -> viewModel.cancel()
                MENU_CLEAN_TASK -> confirmCleanup()
            }
            true
        }
        menu.show()
    }

    private fun confirmCleanup() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.delete_task_file_confirm_title)
            .setMessage(R.string.delete_task_file_confirm_message)
            .setPositiveButton(R.string.action_delete) { _, _ -> viewModel.delete() }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun openFile(task: DownloadTask) {
        val uri = task.finalUri?.takeIf { it.isNotBlank() }?.let(Uri::parse) ?: run {
            val file = File(task.filePath)
            if (!file.exists()) {
                binding.root.notice(getString(R.string.file_not_found))
                return
            }
            FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        }
        val extension = task.fileName.substringAfterLast('.', missingDelimiterValue = "")
        val mime = task.mimeType
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension.lowercase(Locale.ROOT))
            ?: "application/octet-stream"
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            binding.root.notice(getString(R.string.no_app_open))
        }
    }

    private fun copyDiagnostic(state: DetailUiState) {
        val task = state.task ?: return
        val retries = state.chunks.sumOf { it.retryCount }
        val chunkError = state.chunks
            .filter { !it.lastErrorCode.isNullOrBlank() }
            .maxByOrNull { it.retryCount }
            ?.let { getString(R.string.chunk_error_format, it.chunkIndex + 1, it.lastErrorCode) }
        val error = task.errorMessage?.takeIf { it.isNotBlank() }
            ?: chunkError
            ?: getString(R.string.no_chunk_error)
        val range = getString(if (task.supportsRange) R.string.range_support_yes else R.string.range_support_no)
        val connection = if (task.engineMode == EngineMode.MULTI_RANGE) {
            getString(R.string.conn_count_value, task.activeConnections, task.maxConnections)
        } else {
            getString(R.string.conn_count_single)
        }
        val snapshot = listOf(
            getString(R.string.label_diagnostic_snapshot),
            "文件：${task.fileName}",
            "状态：${getString(TaskUi.statusLabelRes(task.status))}",
            "进度：${FileNameUtils.formatSizeProgress(task.downloadedBytes, task.totalBytes)}",
            "Range：$range",
            "连接：$connection",
            "分片重试：$retries",
            "ETag：${task.etag ?: getString(R.string.value_not_provided)}",
            "磁盘：${diskSpaceLabel(task)}",
            "SHA-256：${task.checksumSha256 ?: getString(R.string.value_not_calculated)}",
            "异常：$error"
        ).joinToString("\n")
        copyText(getString(R.string.label_diagnostic_snapshot), snapshot)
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
            setTextColor(ContextCompat.getColor(this@DownloadDetailActivity, R.color.alchemy_text_tab))
            layoutParams = LinearLayout.LayoutParams(dp(84), LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = seg.percent
            progressTintList = android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(this@DownloadDetailActivity, R.color.alchemy_potion)
            )
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(this@DownloadDetailActivity, R.color.alchemy_track_mid)
            )
            layoutParams = LinearLayout.LayoutParams(0, dp(8), 1f)
        }
        val percent = TextView(this).apply {
            text = "${seg.percent}%"
            textSize = 12f
            gravity = android.view.Gravity.END
            setTextColor(ContextCompat.getColor(this@DownloadDetailActivity, R.color.alchemy_brass_light))
            layoutParams = LinearLayout.LayoutParams(dp(44), LinearLayout.LayoutParams.WRAP_CONTENT)
        }

        row.addView(title)
        row.addView(bar)
        row.addView(percent)
        return row
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)

    private fun copyText(text: String) = copyText(getString(R.string.label_download_link), text)

    private fun copyText(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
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
        private const val MENU_FILE_MANAGER = 1
        private const val MENU_CANCEL_TASK = 2
        private const val MENU_CLEAN_TASK = 3

        fun intent(context: Context, taskId: Long): Intent =
            Intent(context, DownloadDetailActivity::class.java).putExtra(EXTRA_TASK_ID, taskId)
    }
}
