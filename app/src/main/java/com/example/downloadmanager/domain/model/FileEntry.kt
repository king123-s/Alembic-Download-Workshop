package com.example.downloadmanager.domain.model

import android.net.Uri
import java.io.File

/**
 * 真实磁盘文件的条目（文件管理中心的展示单元）。
 *
 * 数据来源必须是实际磁盘文件（公共目录或用户授权的 SAF 目录），
 * 不是 Room 下载任务记录。
 *
 * @param file        公共目录文件（SAF 条目为 null）
 * @param uri         SAF 文件 content:// Uri（公共目录条目为 null）
 * @param storageType 所属存储类型
 */
data class FileEntry(
    val name: String,
    val file: File?,
    val uri: Uri?,
    val storageType: StorageType,
    val size: Long,
    val lastModified: Long,
    val mimeType: String?,
    val isDirectory: Boolean = false
) {
    /** 展示用的稳定标识（用于 DiffUtil） */
    val key: String get() = file?.absolutePath ?: uri?.toString() ?: name
}
