package com.example.downloadmanager.ui.files

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.downloadmanager.R
import com.example.downloadmanager.databinding.ItemFileBinding
import com.example.downloadmanager.domain.model.FileEntry
import com.example.downloadmanager.ui.common.FileType
import com.example.downloadmanager.ui.common.TaskUi
import com.example.downloadmanager.util.FileNameUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 文件管理列表适配器：类型色徽章、名称、大小·时间单行信息；
 * 单击 = 多选模式下切换选择 / 普通模式交给外部（打开文件）；
 * 长按 = 进入多选；右侧更多 = 单个文件操作菜单。
 */
class FileAdapter(
    private val onClick: (FileEntry) -> Unit,
    private val onLongClick: (FileEntry) -> Unit,
    private val onToggleSelection: (FileEntry) -> Unit,
    private val onMore: (FileEntry, View) -> Unit
) : ListAdapter<FileEntry, FileAdapter.ViewHolder>(DIFF) {

    private var selectionMode = false
    private var selectedKeys: Set<String> = emptySet()

    fun updateSelection(mode: Boolean, keys: Set<String>) {
        val oldMode = selectionMode
        val oldKeys = selectedKeys
        selectionMode = mode
        selectedKeys = keys
        if (itemCount == 0) return
        if (mode != oldMode) {
            // 进入/退出多选：可见项都要更新复选框可见性，带 payload 避免整卡重绘
            notifyItemRangeChanged(0, itemCount, PAYLOAD_SELECTION)
            return
        }
        // 选中/取消：只刷新状态真正变化的行
        for (i in 0 until itemCount) {
            val key = getItem(i).key
            if ((key in oldKeys) != (key in keys)) notifyItemChanged(i, PAYLOAD_SELECTION)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemFileBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position), selectionMode, selectedKeys)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int, payloads: List<Any>) {
        if (payloads.contains(PAYLOAD_SELECTION)) {
            // 选择态局部刷新：仅更新复选框/描边，不重绑整卡（避免闪烁）
            holder.bindSelectionOnly(getItem(position), selectionMode, selectedKeys)
        } else {
            holder.bind(getItem(position), selectionMode, selectedKeys)
        }
    }

    inner class ViewHolder(private val binding: ItemFileBinding) : RecyclerView.ViewHolder(binding.root) {

        fun bind(entry: FileEntry, selectionMode: Boolean, selectedKeys: Set<String>) {
            val context = binding.root.context
            val type = fileType(entry)
            val typeColor = ContextCompat.getColor(context, TaskUi.fileTypeColorRes(type))

            // 类型色徽章：圆角方块染类型色，图标用纸色
            binding.typeBadge.backgroundTintList = ColorStateList.valueOf(typeColor)
            binding.fileIcon.setImageResource(TaskUi.fileTypeIconRes(type))
            binding.fileIcon.imageTintList = ColorStateList.valueOf(
                ContextCompat.getColor(context, R.color.alchemy_parchment_cream)
            )

            binding.fileNameText.text = entry.name
            binding.metaText.text = buildString {
                append(FileNameUtils.formatBytes(entry.size))
                append(" · ")
                append(SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(entry.lastModified)))
            }

            // 多选
            binding.selectionCheck.isVisible = selectionMode
            binding.selectionCheck.isChecked = entry.key in selectedKeys
            binding.moreButton.isVisible = !selectionMode
            if (entry.key in selectedKeys) {
                binding.root.setStrokeColor(ContextCompat.getColor(context, R.color.status_downloading_bright))
                binding.root.setStrokeWidth(dp(context, 2.5f))
            } else {
                binding.root.setStrokeColor(ContextCompat.getColor(context, R.color.alchemy_brass))
                binding.root.setStrokeWidth(dp(context, 1.5f))
            }

            binding.root.setOnClickListener {
                if (selectionMode) onToggleSelection(entry) else onClick(entry)
            }
            binding.root.setOnLongClickListener {
                onLongClick(entry)
                true
            }
            binding.selectionCheck.setOnClickListener { onToggleSelection(entry) }
            binding.moreButton.setOnClickListener { onMore(entry, binding.moreButton) }
        }

        /** 仅刷新选择态相关控件，不做整卡重绑 */
        fun bindSelectionOnly(entry: FileEntry, selectionMode: Boolean, selectedKeys: Set<String>) {
            val context = binding.root.context
            binding.selectionCheck.isVisible = selectionMode
            binding.selectionCheck.isChecked = entry.key in selectedKeys
            binding.moreButton.isVisible = !selectionMode
            if (selectionMode && entry.key in selectedKeys) {
                binding.root.setStrokeColor(ContextCompat.getColor(context, R.color.status_downloading_bright))
                binding.root.setStrokeWidth(dp(context, 2.5f))
            } else {
                binding.root.setStrokeColor(ContextCompat.getColor(context, R.color.alchemy_brass))
                binding.root.setStrokeWidth(dp(context, 1.5f))
            }
        }
    }

    private fun fileType(entry: FileEntry): FileType =
        if (entry.mimeType.isNullOrBlank()) TaskUi.fileTypeOf(entry.name)
        else when {
            entry.mimeType.startsWith("image/") -> FileType.IMAGE
            entry.mimeType.startsWith("video/") -> FileType.VIDEO
            entry.mimeType.startsWith("audio/") -> FileType.AUDIO
            entry.mimeType.startsWith("text/") || entry.mimeType.contains("pdf") ||
                entry.mimeType.contains("word") || entry.mimeType.contains("document") -> FileType.DOCUMENT
            entry.mimeType.contains("zip") || entry.mimeType.contains("compressed") ||
                entry.mimeType.contains("archive") || entry.mimeType.contains("tar") -> FileType.ARCHIVE
            else -> FileType.GENERIC
        }

    private fun dp(context: android.content.Context, value: Float): Int =
        (value * context.resources.displayMetrics.density).toInt()

    companion object {
        private const val PAYLOAD_SELECTION = "payload_selection"

        private val DIFF = object : DiffUtil.ItemCallback<FileEntry>() {
            override fun areItemsTheSame(oldItem: FileEntry, newItem: FileEntry): Boolean =
                oldItem.key == newItem.key

            override fun areContentsTheSame(oldItem: FileEntry, newItem: FileEntry): Boolean =
                oldItem == newItem
        }
    }
}
