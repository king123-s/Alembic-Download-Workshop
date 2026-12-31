package com.example.downloadmanager.data.file

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.downloadmanager.data.storage.DownloadStorageManager
import com.example.downloadmanager.domain.model.FileEntry
import com.example.downloadmanager.domain.model.StorageType
import com.example.downloadmanager.util.FileNameUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 真实文件管理器（@Singleton）。
 *
 * 扫描默认公共目录 `Download/MyDownloader/` 与用户授权的 SAF 目录，
 * 返回实际存在的磁盘文件（不读取 Room 下载任务列表）。
 */
@Singleton
class FileManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val storageManager: DownloadStorageManager
) {

    /** 扫描所有可访问目录中的真实文件（按修改时间倒序，以下载目录为中心的扁平列表） */
    suspend fun listFiles(): List<FileEntry> = withContext(Dispatchers.IO) {
        val result = ArrayList<FileEntry>()
        runCatching { collectPublicFiles(storageManager.publicDownloadDir(), result) }
        runCatching { collectSafFiles(result) }
        result.sortedByDescending { it.lastModified }
    }

    private fun collectPublicFiles(dir: File, out: MutableList<FileEntry>) {
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (child.isDirectory) {
                collectPublicFiles(child, out)
            } else if (child.isFile) {
                out.add(
                    FileEntry(
                        name = child.name,
                        file = child,
                        uri = null,
                        storageType = StorageType.PUBLIC,
                        size = child.length(),
                        lastModified = child.lastModified(),
                        mimeType = inferMime(child.name)
                    )
                )
            }
        }
    }

    private fun collectSafFiles(out: MutableList<FileEntry>) {
        val tree = storageManager.safTreeUri() ?: return
        val root = DocumentFile.fromTreeUri(context, tree) ?: return
        walkSaf(root, out)
    }

    private fun walkSaf(doc: DocumentFile, out: MutableList<FileEntry>) {
        for (child in doc.listFiles()) {
            if (child.isDirectory) {
                walkSaf(child, out)
            } else if (child.isFile) {
                out.add(
                    FileEntry(
                        name = child.name ?: "未命名",
                        file = null,
                        uri = child.uri,
                        storageType = StorageType.SAF,
                        size = child.length(),
                        lastModified = child.lastModified(),
                        mimeType = child.type
                    )
                )
            }
        }
    }

    /** 删除真实文件（SAF 走 ContentResolver，公共目录走 File） */
    suspend fun delete(entry: FileEntry): Boolean = withContext(Dispatchers.IO) {
        when (entry.storageType) {
            StorageType.PUBLIC -> entry.file?.exists() == true && entry.file?.delete() == true
            StorageType.SAF -> entry.uri?.let { uri ->
                context.contentResolver.delete(uri, null, null) > 0
            } == true
        }
    }

    /** 重命名真实文件；返回重命名后的新条目，失败返回 null */
    suspend fun rename(entry: FileEntry, newName: String): FileEntry? = withContext(Dispatchers.IO) {
        val safe = FileNameUtils.sanitize(newName)
        if (safe.isEmpty()) return@withContext null
        when (entry.storageType) {
            StorageType.PUBLIC -> {
                val file = entry.file ?: return@withContext null
                val target = File(file.parentFile, safe)
                if (target.exists()) return@withContext null
                if (file.renameTo(target)) {
                    FileEntry(
                        name = target.name, file = target, uri = null,
                        storageType = StorageType.PUBLIC, size = target.length(),
                        lastModified = target.lastModified(), mimeType = inferMime(target.name)
                    )
                } else null
            }
            StorageType.SAF -> {
                val uri = entry.uri ?: return@withContext null
                val doc = DocumentFile.fromSingleUri(context, uri) ?: return@withContext null
                if (doc.renameTo(safe)) {
                    FileEntry(
                        name = doc.name ?: safe, file = null, uri = doc.uri,
                        storageType = StorageType.SAF, size = doc.length(),
                        lastModified = doc.lastModified(), mimeType = doc.type
                    )
                } else null
            }
        }
    }

    private fun inferMime(name: String): String? {
        val ext = name.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        if (ext.isEmpty()) return null
        return android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
    }
}
