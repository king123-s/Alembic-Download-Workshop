package com.example.downloadmanager.ui.common

import com.example.downloadmanager.domain.model.DownloadStatus
import com.example.downloadmanager.domain.model.TaskPriority

/**
 * 列表与详情共用的不可变条目模型。
 * 所有字段都来自 Room 中的真实下载任务（或据此派生的速度），UI 不生成任何虚假进度。
 */
data class DownloadItem(
    val id: Long,
    val fileName: String,
    val url: String,
    /** 最终文件绝对路径（用于打开 / 分享 / SHA-256 / 删除本地文件） */
    val filePath: String,
    val status: DownloadStatus,
    /** 0..100，totalBytes 未知时为 0 */
    val progress: Int,
    val downloadedBytes: Long,
    val totalBytes: Long,
    /** 字节/秒；仅在 DOWNLOADING 且采样有效时 > 0 */
    val speedBytesPerSec: Long,
    val errorMessage: String?,
    val priority: TaskPriority = TaskPriority.NORMAL,
    val createdAt: Long = 0L,
    /** 任务成功完成时间（历史档案展示用；未完成为 null） */
    val completedAt: Long? = null
) {
    val indeterminate: Boolean get() = totalBytes <= 0L && status == DownloadStatus.DOWNLOADING

    val remainingBytes: Long get() =
        if (totalBytes > 0L) (totalBytes - downloadedBytes).coerceAtLeast(0L) else 0L

    /** 排序用的大小：未知大小任务退化为已下载字节数，保证排序稳定有意义 */
    val sortSize: Long get() = if (totalBytes > 0L) totalBytes else downloadedBytes

    /** 卡片主操作按钮的语义动作 */
    val primaryAction: PrimaryAction get() = TaskUi.primaryAction(status)
}

/** 单任务操作 */
enum class DownloadAction {
    PAUSE, RESUME, CANCEL, RETRY,

    /** 仅删除任务记录，保留本地最终文件 */
    DELETE_TASK,

    /** 删除任务记录及本地最终文件 */
    DELETE_TASK_AND_FILE
}

/** 按状态决定显示哪些操作按钮 */
fun DownloadItem.canPause(): Boolean =
    status == DownloadStatus.DOWNLOADING || status == DownloadStatus.QUEUED

fun DownloadItem.canResume(): Boolean = status == DownloadStatus.PAUSED

fun DownloadItem.canCancel(): Boolean = status == DownloadStatus.PENDING ||
    status == DownloadStatus.QUEUED ||
    status == DownloadStatus.DOWNLOADING ||
    status == DownloadStatus.PAUSED

fun DownloadItem.canRetry(): Boolean =
    status == DownloadStatus.FAILED || status == DownloadStatus.CANCELLED

/** 已完成任务才有可打开的最终文件 */
fun DownloadItem.canOpen(): Boolean = status == DownloadStatus.COMPLETED

fun DownloadItem.canDelete(): Boolean = true

/** 一次性 UI 事件 */
sealed interface UiEvent {
    data class ShowMessage(val message: String) : UiEvent
}
