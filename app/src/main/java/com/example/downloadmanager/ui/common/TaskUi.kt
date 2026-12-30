package com.example.downloadmanager.ui.common

import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.example.downloadmanager.R
import com.example.downloadmanager.domain.model.DownloadStatus

/** 主页分类 Tab（只改变列表查询条件，不修改任务实际状态） */
enum class DownloadCategory { ALL, DOWNLOADING, COMPLETED, PAUSED, FAILED, WAITING }

/** 排序方式（排序结果必须稳定，使用 id / createdAt 作为次级键，避免 Flow 更新时跳动） */
enum class SortOrder {
    NEWEST_FIRST, OLDEST_FIRST,
    NAME_ASC, NAME_DESC,
    SIZE_DESC, SIZE_ASC,
    PRIORITY,
    PROGRESS_DESC
}

/** 文件类型（用于列表文件图标） */
enum class FileType { VIDEO, AUDIO, IMAGE, ARCHIVE, DOCUMENT, GENERIC }

/** 卡片主操作按钮的语义动作 */
enum class PrimaryAction { PAUSE, RESUME, RETRY, OPEN }

/**
 * 任务状态的展示映射与格式化工具。
 * 只做展示，不改变任何业务状态。
 */
object TaskUi {

    private val VIDEO_EXT = setOf("mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v", "mpg", "mpeg", "3gp", "ts", "rm", "rmvb")
    private val AUDIO_EXT = setOf("mp3", "wav", "flac", "aac", "ogg", "m4a", "wma", "opus", "mid", "midi")
    private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "gif", "bmp", "webp", "svg", "heic", "tif", "tiff", "ico")
    private val ARCHIVE_EXT = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso", "apk", "dmg", "jar")
    private val DOCUMENT_EXT = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv", "epub", "mobi", "rtf", "odt")

    @StringRes
    fun statusLabelRes(status: DownloadStatus): Int = when (status) {
        DownloadStatus.PENDING -> R.string.status_pending
        DownloadStatus.QUEUED -> R.string.status_queued
        DownloadStatus.DOWNLOADING -> R.string.status_downloading
        DownloadStatus.PAUSED -> R.string.status_paused
        DownloadStatus.COMPLETED -> R.string.status_completed
        DownloadStatus.FAILED -> R.string.status_failed
        DownloadStatus.CANCELLED -> R.string.status_cancelled
    }

    @ColorRes
    fun statusColorRes(status: DownloadStatus): Int = when (status) {
        DownloadStatus.PENDING -> R.color.status_pending
        DownloadStatus.QUEUED -> R.color.status_queued
        DownloadStatus.DOWNLOADING -> R.color.status_downloading
        DownloadStatus.PAUSED -> R.color.status_paused
        DownloadStatus.COMPLETED -> R.color.status_completed
        DownloadStatus.FAILED -> R.color.status_failed
        DownloadStatus.CANCELLED -> R.color.status_cancelled
    }

    fun matches(category: DownloadCategory, status: DownloadStatus): Boolean = when (category) {
        DownloadCategory.ALL -> true
        DownloadCategory.DOWNLOADING -> status == DownloadStatus.DOWNLOADING
        DownloadCategory.COMPLETED -> status == DownloadStatus.COMPLETED
        DownloadCategory.PAUSED -> status == DownloadStatus.PAUSED
        // 已取消任务没有独立的分类入口，继续归入「失败」以保证可见
        DownloadCategory.FAILED -> status == DownloadStatus.FAILED || status == DownloadStatus.CANCELLED
        DownloadCategory.WAITING -> status == DownloadStatus.PENDING || status == DownloadStatus.QUEUED
    }

    /** 根据文件扩展名推断文件类型，未知类型回退 GENERIC */
    fun fileTypeOf(fileName: String): FileType {
        val ext = fileName.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        return when (ext) {
            in VIDEO_EXT -> FileType.VIDEO
            in AUDIO_EXT -> FileType.AUDIO
            in IMAGE_EXT -> FileType.IMAGE
            in ARCHIVE_EXT -> FileType.ARCHIVE
            in DOCUMENT_EXT -> FileType.DOCUMENT
            else -> FileType.GENERIC
        }
    }

    @DrawableRes
    fun fileTypeIconRes(type: FileType): Int = when (type) {
        FileType.VIDEO -> R.drawable.ic_file_video
        FileType.AUDIO -> R.drawable.ic_file_audio
        FileType.IMAGE -> R.drawable.ic_file_image
        FileType.ARCHIVE -> R.drawable.ic_file_archive
        FileType.DOCUMENT -> R.drawable.ic_file_document
        FileType.GENERIC -> R.drawable.ic_file_generic
    }

    @ColorRes
    fun fileTypeColorRes(type: FileType): Int = when (type) {
        FileType.VIDEO -> R.color.file_type_video
        FileType.AUDIO -> R.color.file_type_audio
        FileType.IMAGE -> R.color.file_type_image
        FileType.ARCHIVE -> R.color.file_type_archive
        FileType.DOCUMENT -> R.color.file_type_document
        FileType.GENERIC -> R.color.file_type_generic
    }

    /** 根据状态决定卡片主操作按钮：暂停 / 继续 / 重试 / 打开 */
    fun primaryAction(status: DownloadStatus): PrimaryAction = when (status) {
        DownloadStatus.PENDING, DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> PrimaryAction.PAUSE
        DownloadStatus.PAUSED -> PrimaryAction.RESUME
        DownloadStatus.FAILED, DownloadStatus.CANCELLED -> PrimaryAction.RETRY
        DownloadStatus.COMPLETED -> PrimaryAction.OPEN
    }

    @StringRes
    fun primaryActionLabelRes(action: PrimaryAction): Int = when (action) {
        PrimaryAction.PAUSE -> R.string.action_pause
        PrimaryAction.RESUME -> R.string.action_resume
        PrimaryAction.RETRY -> R.string.action_retry
        PrimaryAction.OPEN -> R.string.action_open
    }

    /** 预计剩余时间；无法估算返回「未知」 */
    fun formatEta(speedBytesPerSec: Long, remainingBytes: Long): String {
        if (speedBytesPerSec <= 0L || remainingBytes <= 0L) return ""
        val seconds = remainingBytes / speedBytesPerSec
        return formatDuration(seconds)
    }

    fun formatDuration(totalSeconds: Long): String {
        if (totalSeconds < 0) return ""
        if (totalSeconds < 60) return "${totalSeconds}秒"
        val minutes = totalSeconds / 60
        if (minutes < 60) return "${minutes}分${totalSeconds % 60}秒"
        val hours = minutes / 60
        return "${hours}时${minutes % 60}分"
    }
}
