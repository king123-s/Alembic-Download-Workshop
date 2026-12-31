package com.example.downloadmanager.ui.home

import android.content.Context
import android.content.res.Configuration
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.downloadmanager.R
import com.example.downloadmanager.databinding.ItemDownloadBinding
import com.example.downloadmanager.domain.model.DownloadStatus
import com.example.downloadmanager.domain.model.TaskPriority
import com.example.downloadmanager.ui.common.DownloadItem
import com.example.downloadmanager.ui.common.TaskUi
import com.example.downloadmanager.util.FileNameUtils
import kotlin.math.roundToInt

/**
 * 下载列表适配器。负责展示文件类型图标、文件名、进度、单行信息（状态/速度/剩余/大小）、错误信息；
 * 单击进入详情、长按进入多选、点击文件图标在多选中切换选择；按状态显示主操作按钮（暂停/继续/重试/打开）。
 *
 * historyMode = true 时为「工坊档案室」只读模式：隐藏操作按钮与多选，显示真实完成时间，不做任何状态变更。
 */
class DownloadAdapter(
    private val onClick: (DownloadItem) -> Unit,
    private val onLongClick: (DownloadItem) -> Unit,
    private val onToggleSelection: (Long) -> Unit,
    private val onPrimaryAction: (DownloadItem) -> Unit,
    private val historyMode: Boolean = false
) : ListAdapter<DownloadItem, DownloadAdapter.ViewHolder>(DIFF) {

    private var selectionMode = false
    private var selectedIds: Set<Long> = emptySet()

    fun updateSelection(mode: Boolean, ids: Set<Long>) {
        val changed = mode != selectionMode || ids != selectedIds
        selectionMode = mode
        selectedIds = ids
        if (changed) {
            notifyItemRangeChanged(0, itemCount.coerceAtLeast(1))
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemDownloadBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position), selectionMode && !historyMode, selectedIds)
    }

    inner class ViewHolder(private val binding: ItemDownloadBinding) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: DownloadItem, mode: Boolean, selected: Set<Long>) {
            val context = binding.root.context

            // 药剂瓶 + 黄铜进度条（液面 = 进度，液体颜色 = 文件类型药水色）
            val type = TaskUi.fileTypeOf(item.fileName)
            val typeColor = ContextCompat.getColor(context, TaskUi.fileTypeColorRes(type))
            val progress = item.progress.coerceIn(0, 100)
            binding.potionBottle.setLiquidColor(typeColor)
            binding.potionBottle.setProgress(progress)
            binding.potionBottle.setActive(item.status == DownloadStatus.DOWNLOADING)
            binding.potionBottle.setCompleted(item.status == DownloadStatus.COMPLETED)
            binding.brassProgress.setFillColor(typeColor)
            binding.brassProgress.setProgress(progress)

            binding.fileNameText.text = item.fileName

            // 优先级徽标：仅非普通优先级展示
            binding.priorityBadge.isVisible = item.priority != TaskPriority.NORMAL
            binding.priorityBadge.text = when (item.priority) {
                TaskPriority.HIGH -> context.getString(R.string.priority_high_short)
                TaskPriority.LOW -> context.getString(R.string.priority_low_short)
                else -> ""
            }

            // 单行信息：状态 / 进度 / 速度 / 剩余时间 / 大小 /（档案模式）完成时间
            val size = FileNameUtils.formatSizeProgress(item.downloadedBytes, item.totalBytes)
            val parts = mutableListOf<String>()
            if (item.status == DownloadStatus.DOWNLOADING && !historyMode) {
                if (item.totalBytes > 0) parts += "${item.progress.coerceIn(0, 100)}%"
                parts += FileNameUtils.formatSpeed(item.speedBytesPerSec)
                val eta = TaskUi.formatEta(item.speedBytesPerSec, item.remainingBytes)
                if (eta.isNotEmpty()) parts += "剩 $eta"
            } else {
                parts += context.getString(TaskUi.statusLabelRes(item.status))
            }
            parts += size
            if (historyMode) item.completedAt?.takeIf { it > 0L }?.let {
                parts += java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
                    .format(java.util.Date(it))
            }
            binding.metaText.text = parts.joinToString(" · ")

            val error = item.errorMessage
            val showError = item.status == DownloadStatus.FAILED && !error.isNullOrBlank()
            binding.errorText.isVisible = showError
            if (showError) binding.errorText.text = context.getString(R.string.error_prefix, error)

            // 多选（历史模式不进入多选）：选中 = 红色火漆封印，未选中 = 黄铜圆环
            val selectedState = mode && item.id in selected
            binding.selectionCheck.isVisible = mode
            binding.selectionCheck.isSelected = selectedState
            binding.cardSurface.isSelected = selectedState
            if (selectedState) {
                val isDarkMode = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
                val strokeColor = if (isDarkMode) R.color.status_downloading_bright else R.color.alchemy_brass
                binding.root.setStrokeColor(ContextCompat.getColor(context, strokeColor))
                binding.root.setStrokeWidth(dp(context, 2.5f))
            } else {
                binding.root.setStrokeColor(ContextCompat.getColor(context, R.color.alchemy_brass))
                binding.root.setStrokeWidth(dp(context, 1.5f))
            }

            // 主操作按钮：火漆印拨杆（暂停 / 继续 / 重试 / 打开），多选模式 / 历史模式下隐藏
            val action = item.primaryAction
            binding.primaryButton.contentDescription = context.getString(TaskUi.primaryActionLabelRes(action))
            binding.primaryButton.setImageResource(TaskUi.primaryActionIconRes(action))
            binding.primaryButton.isVisible = !mode && !historyMode
            // 火漆印按状态染色：失败/取消 = 火漆红，完成 = 金液，其余 = 锻造黄铜
            val failed = item.status == DownloadStatus.FAILED || item.status == DownloadStatus.CANCELLED
            val sealColor = when {
                failed -> R.color.alchemy_seal
                item.status == DownloadStatus.COMPLETED -> R.color.alchemy_elixir_gold
                else -> R.color.alchemy_brass_light
            }
            binding.primaryButton.backgroundTintList =
                android.content.res.ColorStateList.valueOf(ContextCompat.getColor(context, sealColor))
            binding.primaryButton.imageTintList = android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(
                    context,
                    if (failed) R.color.alchemy_parchment_cream else R.color.alchemy_ink
                )
            )

            binding.root.setOnClickListener {
                if (mode) onToggleSelection(item.id) else onClick(item)
            }
            binding.root.setOnLongClickListener {
                if (historyMode) return@setOnLongClickListener false
                onLongClick(item)
                true
            }
            binding.selectionCheck.setOnClickListener { onToggleSelection(item.id) }
            binding.primaryButton.setOnClickListener { onPrimaryAction(item) }
        }
    }

    companion object {
        private fun dp(context: Context, value: Float): Int =
            (value * context.resources.displayMetrics.density).roundToInt()

        private val DIFF = object : DiffUtil.ItemCallback<DownloadItem>() {
            override fun areItemsTheSame(oldItem: DownloadItem, newItem: DownloadItem): Boolean =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: DownloadItem, newItem: DownloadItem): Boolean =
                oldItem == newItem
        }
    }
}
