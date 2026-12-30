package com.example.downloadmanager.ui.home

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

/**
 * 下载列表适配器。负责展示文件类型图标、文件名、状态、进度、大小/百分比、实时速度、剩余时间、错误信息；
 * 单击进入详情、长按进入多选、点击文件图标在多选中切换选择；按状态显示主操作按钮（暂停/继续/重试/打开）与更多菜单入口。
 */
class DownloadAdapter(
    private val onClick: (DownloadItem) -> Unit,
    private val onLongClick: (DownloadItem) -> Unit,
    private val onToggleSelection: (Long) -> Unit,
    private val onPrimaryAction: (DownloadItem) -> Unit,
    private val onMore: (DownloadItem, View) -> Unit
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
        holder.bind(getItem(position), selectionMode, selectedIds)
    }

    inner class ViewHolder(private val binding: ItemDownloadBinding) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: DownloadItem, mode: Boolean, selected: Set<Long>) {
            val context = binding.root.context

            // 文件类型图标（按扩展名区分，颜色随类型变化）
            val type = TaskUi.fileTypeOf(item.fileName)
            binding.fileIcon.setImageResource(TaskUi.fileTypeIconRes(type))
            binding.fileIcon.setColorFilter(ContextCompat.getColor(context, TaskUi.fileTypeColorRes(type)))

            binding.fileNameText.text = item.fileName
            binding.statusText.setText(TaskUi.statusLabelRes(item.status))
            binding.statusText.setTextColor(ContextCompat.getColor(context, TaskUi.statusColorRes(item.status)))

            // 优先级徽标：仅非普通优先级展示
            binding.priorityBadge.isVisible = item.priority != TaskPriority.NORMAL
            binding.priorityBadge.text = when (item.priority) {
                TaskPriority.HIGH -> context.getString(R.string.priority_high_short)
                TaskPriority.LOW -> context.getString(R.string.priority_low_short)
                else -> ""
            }

            binding.progressBar.isIndeterminate = item.indeterminate
            if (!item.indeterminate) binding.progressBar.progress = item.progress.coerceIn(0, 100)

            // 大小 / 百分比
            binding.sizeText.text = FileNameUtils.formatSizeProgress(item.downloadedBytes, item.totalBytes)
            binding.percentText.text = when {
                item.totalBytes > 0L -> "${item.progress.coerceIn(0, 100)}%"
                item.status == DownloadStatus.COMPLETED -> "100%"
                else -> "--"
            }

            // 速度 + 剩余时间
            val speedText = if (item.status == DownloadStatus.DOWNLOADING) {
                FileNameUtils.formatSpeed(item.speedBytesPerSec)
            } else ""
            binding.speedText.text = speedText
            binding.speedText.isVisible = speedText.isNotEmpty()

            val eta = TaskUi.formatEta(item.speedBytesPerSec, item.remainingBytes)
            binding.etaText.isVisible = eta.isNotEmpty()
            binding.etaText.text = if (eta.isNotEmpty()) "剩余 $eta" else ""

            val error = item.errorMessage
            val showError = item.status == DownloadStatus.FAILED && !error.isNullOrBlank()
            binding.errorText.isVisible = showError
            if (showError) binding.errorText.text = context.getString(R.string.error_prefix, error)

            // 多选
            binding.selectionCheck.isVisible = mode
            binding.selectionCheck.isChecked = item.id in selected
            val selectedColor = ContextCompat.getColor(context, R.color.status_downloading)
            if (mode && item.id in selected) {
                binding.root.setStrokeColor(selectedColor)
                binding.root.setStrokeWidth(2)
            } else {
                binding.root.setStrokeWidth(0)
            }

            // 主操作按钮：多选模式下隐藏
            val action = item.primaryAction
            binding.primaryButton.setText(TaskUi.primaryActionLabelRes(action))
            binding.actionRow.isVisible = !mode

            binding.root.setOnClickListener {
                if (mode) onToggleSelection(item.id) else onClick(item)
            }
            binding.root.setOnLongClickListener {
                onLongClick(item)
                true
            }
            binding.fileIcon.setOnClickListener {
                if (mode) onToggleSelection(item.id) else onClick(item)
            }
            binding.selectionCheck.setOnClickListener { onToggleSelection(item.id) }
            binding.primaryButton.setOnClickListener { onPrimaryAction(item) }
            binding.moreButton.setOnClickListener { onMore(item, binding.moreButton) }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<DownloadItem>() {
            override fun areItemsTheSame(oldItem: DownloadItem, newItem: DownloadItem): Boolean =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: DownloadItem, newItem: DownloadItem): Boolean =
                oldItem == newItem
        }
    }
}
