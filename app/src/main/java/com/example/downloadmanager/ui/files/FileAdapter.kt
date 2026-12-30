package com.example.downloadmanager.ui.files

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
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
 * 文件管理列表适配器：展示真实磁盘文件的图标、名称、大小、修改时间。
 */
class FileAdapter(
    private val onClick: (FileEntry) -> Unit,
    private val onMore: (FileEntry, View) -> Unit
) : ListAdapter<FileEntry, FileAdapter.ViewHolder>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemFileBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(private val binding: ItemFileBinding) : RecyclerView.ViewHolder(binding.root) {

        fun bind(entry: FileEntry) {
            val context = binding.root.context
            val type = fileType(entry)
            binding.fileIcon.setImageResource(TaskUi.fileTypeIconRes(type))
            binding.fileIcon.setColorFilter(ContextCompat.getColor(context, TaskUi.fileTypeColorRes(type)))
            binding.fileNameText.text = entry.name
            binding.sizeText.text = FileNameUtils.formatBytes(entry.size)
            binding.timeText.text = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                .format(Date(entry.lastModified))

            binding.root.setOnClickListener { onClick(entry) }
            binding.moreButton.setOnClickListener { onMore(entry, binding.moreButton) }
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

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<FileEntry>() {
            override fun areItemsTheSame(oldItem: FileEntry, newItem: FileEntry): Boolean =
                oldItem.key == newItem.key

            override fun areContentsTheSame(oldItem: FileEntry, newItem: FileEntry): Boolean =
                oldItem == newItem
        }
    }
}
