package com.example.downloadmanager.data.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.downloadmanager.domain.model.DownloadStatus
import com.example.downloadmanager.domain.model.EngineMode
import com.example.downloadmanager.domain.model.SchedulerMode
import com.example.downloadmanager.domain.model.StorageType
import com.example.downloadmanager.domain.model.TaskPriority

@Entity(
    tableName = "download_tasks",
    indices = [Index(value = ["status"]), Index(value = ["createdAt"])]
)
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val url: String,
    val fileName: String,
    /** 最终文件绝对路径 */
    val filePath: String,
    /** 临时文件绝对路径（`<fileName>.part`），未完成的数据只写到这里 */
    val tempFilePath: String,
    /** 业务状态（持久化为枚举名 TEXT） */
    val status: DownloadStatus,
    /** 总大小，-1 表示未知 */
    val totalBytes: Long,
    /** 已落盘的字节数（来自临时文件实际长度 / 实时写入计数） */
    val downloadedBytes: Long,
    /** 0..100，totalBytes 未知时为 0 */
    val progress: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val errorMessage: String?,
    /** 最近一次响应返回的 ETag，用于 If-Range 校验 */
    val etag: String?,
    /** Range 能力探测结果（服务器是否支持多连接分段下载） */
    val supportsRange: Boolean = false,
    /** 强 ETag（禁止存弱 ETag `W/` 作为 If-Range） */
    val strongEtag: String? = null,
    /** 探测得到的 Last-Modified */
    val lastModified: String? = null,
    /** 探测后的最终 URL（重定向之后的真实地址） */
    val finalUrl: String? = null,
    /** 当前引擎模式 */
    val engineMode: EngineMode = EngineMode.SINGLE,
    /** 调度策略快照 */
    val schedulerMode: SchedulerMode = SchedulerMode.HYBRID_SPEED,
    /** Segment 数量 */
    val segmentCount: Int = 0,
    /** 实际活跃 HTTP 连接数 */
    val activeConnections: Int = 0,
    /** 当前任务连接数上限快照 */
    val maxConnections: Int = 1,
    /** 任务优先级（非抢占式，仅影响空闲槽位调度顺序） */
    val priority: TaskPriority = TaskPriority.NORMAL,
    /** 下载完成后的本地 SHA-256 摘要（用于文件标识与完整性记录） */
    val checksumSha256: String? = null,
    /** 任务实际开始执行时间（首次进入 DOWNLOADING 时记录，暂停恢复不覆盖） */
    val startedAt: Long? = null,
    /** 任务成功完成时间（最终文件落地、完成状态提交时记录） */
    val completedAt: Long? = null,
    /** 累计活动下载耗时（毫秒，排队与暂停时间不计入） */
    val activeTimeMs: Long = 0L,
    /** 本任务历史峰值下载速度（字节/秒，基于真实速度采样） */
    val peakSpeedBps: Long = 0L,
    /** 最终文件的 content:// Uri（SAF 目录交付时有效；公共目录为 null） */
    val finalUri: String? = null,
    /** 最终文件存储类型（PUBLIC / SAF） */
    val storageType: StorageType = StorageType.PUBLIC,
    /** 最终文件的 MIME 类型（来自探测 / Content-Type / 扩展名兜底） */
    val mimeType: String? = null
)
