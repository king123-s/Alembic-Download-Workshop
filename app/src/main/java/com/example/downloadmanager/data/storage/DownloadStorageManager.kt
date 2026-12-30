package com.example.downloadmanager.data.storage

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.documentfile.provider.DocumentFile
import com.example.downloadmanager.data.settings.SettingsStore
import com.example.downloadmanager.domain.model.StorageType
import com.example.downloadmanager.util.FileNameUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** 一次最终文件交付结果 */
sealed interface DeliveryResult {
    /** 公共目录交付：返回最终文件 */
    data class Public(val file: File) : DeliveryResult

    /** SAF 目录交付：返回最终文件的 content:// Uri 与实际文件名 */
    data class Saf(val uri: Uri, val name: String) : DeliveryResult
}

/**
 * 下载存储管理器（@Singleton）。
 *
 * 职责：
 * - 提供应用专属临时目录（`.part` 文件始终写在这里，不随最终目录变化）；
 * - 提供默认公共目录 `Download/MyDownloader/`；
 * - 管理用户通过 `ACTION_OPEN_DOCUMENT_TREE` 选择的 SAF 目录（持久化 Uri）；
 * - 把下载完成的临时文件流式交付到最终目录（公共目录 / SAF 目录）。
 *
 * 大文件采用流式复制，不整体读入内存；交付失败时保留临时文件，由调用方决定是否重试。
 */
@Singleton
class DownloadStorageManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsStore: SettingsStore
) {

    /** 应用专属临时目录：`Android/data/<pkg>/files/Download/DownloadManager`（未完成文件 `.part`） */
    fun tempDir(): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.filesDir, "downloads")
        val dir = File(base, "DownloadManager")
        if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory) {
            throw IllegalStateException("无法创建临时目录：${dir.absolutePath}")
        }
        return dir
    }

    /** 默认公共目录：`Download/MyDownloader/`（Android 10+ 免权限，10 以下需运行时存储权限） */
    fun publicDownloadDir(): File {
        val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            ?: throw IllegalStateException("公共下载目录不可用")
        val dir = File(base, "MyDownloader")
        if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory) {
            throw IllegalStateException("无法创建公共下载目录：${dir.absolutePath}")
        }
        return dir
    }

    /** 当前生效的存储类型：用户选择了 SAF 目录则为 SAF，否则为 PUBLIC */
    fun currentStorageType(): StorageType =
        if (safTreeUri() != null) StorageType.SAF else StorageType.PUBLIC

    /** 用户授权的 SAF 目录 Uri（未选择 / 授权失效时返回 null） */
    fun safTreeUri(): Uri? {
        val raw = settingsStore.settings().downloadDirUri
        if (raw.isBlank()) return null
        val uri = Uri.parse(raw)
        return if (uri.scheme == "content") uri else null
    }

    /** 当前保存位置的展示名称（用于设置页 / 确认弹窗） */
    fun displayName(): String {
        val tree = safTreeUri() ?: return publicDownloadDir().absolutePath
        return runCatching {
            DocumentFile.fromTreeUri(context, tree)?.name?.takeIf { it.isNotBlank() } ?: tree.toString()
        }.getOrDefault(tree.toString())
    }

    /**
     * 把已完整下载的临时文件交付到最终位置。
     *
     * @param storageType 创建任务时确定的目标存储类型；已存在的最终文件绝不覆盖，改用不冲突的新名字。
     */
    suspend fun deliver(
        tempFile: File,
        fileName: String,
        mimeType: String?,
        storageType: StorageType
    ): DeliveryResult {
        return when (storageType) {
            StorageType.PUBLIC -> DeliveryResult.Public(deliverToPublic(tempFile, fileName))
            StorageType.SAF -> deliverToSaf(tempFile, fileName, mimeType)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 公共目录交付
    // ---------------------------------------------------------------------------------------------

    private fun deliverToPublic(tempFile: File, fileName: String): File {
        val dir = publicDownloadDir()
        val targetDir = if (settingsStore.settings().autoClassify) {
            val category = classifyLabel(fileName)
            val sub = File(dir, category)
            if (!sub.exists() && !sub.mkdirs() && !sub.isDirectory) dir else sub
        } else dir
        val reserved = emptySet<String>()
        val unique = FileNameUtils.resolveUniqueName(targetDir, FileNameUtils.sanitize(fileName), reserved)
        val target = File(targetDir, unique)
        if (tempFile.absolutePath == target.absolutePath) return target
        copyStreaming(tempFile, target)
        return target
    }

    /** 按扩展名分类到中文子目录（自动分类失败回退到根目录，不影响下载成功状态） */
    private fun classifyLabel(fileName: String): String {
        val ext = fileName.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        return when (ext) {
            "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v", "mpg", "mpeg", "3gp", "ts", "rm", "rmvb" -> "视频"
            "mp3", "wav", "flac", "aac", "ogg", "m4a", "wma", "opus", "mid", "midi" -> "音频"
            "jpg", "jpeg", "png", "gif", "bmp", "webp", "svg", "heic", "tif", "tiff", "ico" -> "图片"
            "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso", "apk", "dmg", "jar" -> "压缩包"
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv", "epub", "mobi", "rtf", "odt" -> "文档"
            else -> "其他"
        }
    }

    // ---------------------------------------------------------------------------------------------
    // SAF 目录交付
    // ---------------------------------------------------------------------------------------------

    private fun deliverToSaf(tempFile: File, fileName: String, mimeType: String?): DeliveryResult.Saf {
        val tree = safTreeUri() ?: throw IllegalStateException("SAF 目录授权已失效，请重新选择下载目录")
        val root = DocumentFile.fromTreeUri(context, tree)
            ?: throw IllegalStateException("无法访问 SAF 目录，请重新授权")
        if (!root.canWrite()) throw IllegalStateException("SAF 目录不可写，请重新授权")

        val safeName = FileNameUtils.sanitize(fileName)
        val target = allocateSafName(root, safeName, mimeType)
            ?: throw IOException("无法在 SAF 目录中创建文件：$safeName")

        context.contentResolver.openOutputStream(target.uri)?.use { output ->
            tempFile.inputStream().use { input -> input.copyTo(output, COPY_BUFFER) }
        } ?: throw IOException("无法打开 SAF 文件输出流")
        return DeliveryResult.Saf(target.uri, target.name ?: safeName)
    }

    /** 在 SAF 目录中分配不冲突的文件名（已存在时追加 (1)、(2)…） */
    private fun allocateSafName(root: DocumentFile, name: String, mimeType: String?): DocumentFile? {
        if (root.findFile(name) == null) {
            return root.createFile(mimeType ?: "application/octet-stream", name)
        }
        val (stem, ext) = FileNameUtils.splitExtension(name)
        var index = 1
        while (true) {
            val candidate = if (ext.isEmpty()) "$stem ($index)" else "$stem ($index).$ext"
            if (root.findFile(candidate) == null) {
                return root.createFile(mimeType ?: "application/octet-stream", candidate)
            }
            index++
        }
    }

    private fun copyStreaming(source: File, target: File) {
        source.inputStream().use { input ->
            target.outputStream().use { output -> input.copyTo(output, COPY_BUFFER) }
        }
    }

    companion object {
        private const val COPY_BUFFER = 64 * 1024
    }
}
