package com.example.downloadmanager.domain.model

/**
 * 下载任务的领域模型。
 *
 * @param filePath      最终文件的绝对路径（下载完成后临时文件会被重命名到此处）
 * @param tempFilePath  临时文件（未完成文件）的绝对路径，命名规则为 `<fileName>.part`
 * @param totalBytes    文件总大小；-1 表示未知（服务器未返回 Content-Length / Content-Range 总长度）
 * @param progress      0..100；totalBytes 未知时为 0
 * @param etag          上一次响应返回的 ETag，用于续传时的 If-Range 校验
 */
data class DownloadTask(
    val id: Long,
    val url: String,
    val fileName: String,
    val filePath: String,
    val tempFilePath: String,
    val status: DownloadStatus,
    val totalBytes: Long,
    val downloadedBytes: Long,
    val progress: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val errorMessage: String?,
    val etag: String?,
    val supportsRange: Boolean = false,
    val engineMode: EngineMode = EngineMode.SINGLE,
    val schedulerMode: SchedulerMode = SchedulerMode.HYBRID_SPEED,
    val segmentCount: Int = 0,
    val activeConnections: Int = 0,
    val maxConnections: Int = 1,
    val priority: TaskPriority = TaskPriority.NORMAL,
    /** 下载完成后的本地 SHA-256 摘要 */
    val checksumSha256: String? = null,
    /** 任务实际开始执行时间（首次进入 DOWNLOADING 时记录） */
    val startedAt: Long? = null,
    /** 任务成功完成时间 */
    val completedAt: Long? = null,
    /** 累计活动下载耗时（毫秒，排队与暂停不计入） */
    val activeTimeMs: Long = 0L,
    /** 本任务历史峰值下载速度（字节/秒） */
    val peakSpeedBps: Long = 0L,
    /** 最终文件的 content:// Uri（SAF 目录交付时有效） */
    val finalUri: String? = null,
    /** 最终文件存储类型 */
    val storageType: StorageType = StorageType.PUBLIC,
    /** 最终文件 MIME 类型 */
    val mimeType: String? = null
)

