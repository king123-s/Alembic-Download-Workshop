package com.example.downloadmanager.domain.model

/**
 * 下载任务最终文件的存储类型。
 *
 * - [PUBLIC]：普通公共目录文件（`Download/MyDownloader/`），用绝对路径 [filePath] 表示；
 * - [SAF]：用户通过 `ACTION_OPEN_DOCUMENT_TREE` 授权的自定义目录，用 content:// Uri 表示。
 *
 * 临时文件（`.part`）始终写入应用专属目录，下载完成后再交付到最终存储位置。
 */
enum class StorageType {
    PUBLIC,
    SAF
}
