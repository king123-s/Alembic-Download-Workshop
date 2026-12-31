package com.example.downloadmanager.ui.detail

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import com.example.downloadmanager.R
import com.example.downloadmanager.databinding.ActivityFileDetailBinding
import com.example.downloadmanager.domain.model.FileEntry
import com.example.downloadmanager.domain.model.StorageType
import com.example.downloadmanager.ui.common.FileType
import com.example.downloadmanager.ui.common.TaskUi
import com.example.downloadmanager.ui.common.enableWorkshopEdgeToEdge
import com.example.downloadmanager.ui.common.notice
import com.example.downloadmanager.util.FileNameUtils
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 文件详情页：展示文件名、类型徽章、大小、修改时间、所属存储与完整路径，并提供打开 / 分享入口。
 */
class FileDetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityFileDetailBinding
    private lateinit var entry: FileEntry

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableWorkshopEdgeToEdge()
        binding = ActivityFileDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        entry = loadEntry() ?: run {
            finish()
            return
        }

        render()
        binding.backButton.setOnClickListener { finish() }
        binding.openButton.setOnClickListener { openFile() }
        binding.shareButton.setOnClickListener { shareFile() }
    }

    /** 从 Intent 重建 FileEntry（PUBLIC 用路径，SAF 用 DocumentFile） */
    private fun loadEntry(): FileEntry? {
        val type = intent.getStringExtra(EXTRA_STORAGE) ?: return null
        return when (StorageType.valueOf(type)) {
            StorageType.PUBLIC -> {
                val path = intent.getStringExtra(EXTRA_PATH) ?: return null
                val file = File(path)
                if (!file.exists()) return null
                FileEntry(
                    name = file.name, file = file, uri = null,
                    storageType = StorageType.PUBLIC, size = file.length(),
                    lastModified = file.lastModified(),
                    mimeType = inferMime(file.name)
                )
            }
            StorageType.SAF -> {
                val uri = intent.getStringExtra(EXTRA_URI)?.let { Uri.parse(it) } ?: return null
                val doc = DocumentFile.fromSingleUri(this, uri) ?: return null
                FileEntry(
                    name = doc.name ?: "未命名", file = null, uri = doc.uri,
                    storageType = StorageType.SAF, size = doc.length(),
                    lastModified = doc.lastModified(), mimeType = doc.type
                )
            }
        }
    }

    private fun render() {
        val type = fileTypeOf(entry)
        val typeColor = ContextCompat.getColor(this, TaskUi.fileTypeColorRes(type))
        binding.typeBadge.backgroundTintList = android.content.res.ColorStateList.valueOf(typeColor)
        binding.fileIcon.setImageResource(TaskUi.fileTypeIconRes(type))
        binding.fileIcon.imageTintList = android.content.res.ColorStateList.valueOf(
            ContextCompat.getColor(this, R.color.alchemy_parchment_cream)
        )

        binding.nameText.text = entry.name
        binding.typeText.text = entry.mimeType ?: inferMime(entry.name) ?: "未知类型"
        binding.sizeText.text = FileNameUtils.formatBytes(entry.size)
        binding.timeText.text = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
            .format(Date(entry.lastModified))
        binding.storageText.setText(
            if (entry.storageType == StorageType.PUBLIC) R.string.file_storage_public else R.string.file_storage_saf
        )
        binding.pathText.text = entry.file?.absolutePath ?: entry.uri?.toString() ?: entry.name
    }

    private fun openFile() {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uriOf(entry), mimeOf(entry))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            binding.root.notice(getString(R.string.no_app_open))
        }
    }

    private fun shareFile() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeOf(entry)
            putExtra(Intent.EXTRA_STREAM, uriOf(entry))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent.createChooser(intent, getString(R.string.file_action_share)))
        } catch (_: Exception) {
            binding.root.notice(getString(R.string.no_app_open))
        }
    }

    private fun uriOf(entry: FileEntry): Uri = when (entry.storageType) {
        StorageType.PUBLIC -> FileProvider.getUriForFile(
            this, "${packageName}.fileprovider", entry.file!!
        )
        StorageType.SAF -> entry.uri!!
    }

    private fun mimeOf(entry: FileEntry): String =
        entry.mimeType ?: run {
            val ext = entry.name.substringAfterLast('.', missingDelimiterValue = "").lowercase()
            android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                ?: "application/octet-stream"
        }

    private fun inferMime(name: String): String? {
        val ext = name.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        if (ext.isEmpty()) return null
        return android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
    }

    private fun fileTypeOf(entry: FileEntry): FileType =
        if (entry.mimeType.isNullOrBlank()) TaskUi.fileTypeOf(entry.name) else FileType.GENERIC

    companion object {
        private const val EXTRA_PATH = "extra_path"
        private const val EXTRA_URI = "extra_uri"
        private const val EXTRA_STORAGE = "extra_storage"

        fun intent(context: Context, entry: FileEntry): Intent =
            Intent(context, FileDetailActivity::class.java).apply {
                putExtra(EXTRA_STORAGE, entry.storageType.name)
                entry.file?.let { putExtra(EXTRA_PATH, it.absolutePath) }
                entry.uri?.let { putExtra(EXTRA_URI, it.toString()) }
            }
    }
}
