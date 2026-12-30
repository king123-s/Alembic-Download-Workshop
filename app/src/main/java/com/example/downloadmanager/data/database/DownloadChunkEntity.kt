package com.example.downloadmanager.data.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.downloadmanager.domain.model.ChunkStatus

/**
 * 最小调度工作单元（Chunk），属于某个 Segment。
 * 可被连接领取（claim/lease）、重试、抢占。
 *
 * 区间统一左闭右开 `[startByte, endExclusive)`。
 */
@Entity(
    tableName = "download_chunks",
    indices = [
        Index(value = ["taskId", "status", "nextRetryAt"]),
        Index(value = ["segmentId", "status", "chunkIndex"])
    ]
)
data class DownloadChunkEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val taskId: Long,
    val segmentId: Long,
    /** 全文件 Chunk 顺序号 */
    val chunkIndex: Int,
    val startByte: Long,
    val endExclusive: Long,
    /** 已落盘且可恢复的字节数 */
    val downloadedBytes: Long = 0L,
    val status: ChunkStatus = ChunkStatus.PENDING,
    val retryCount: Int = 0,
    /** 当前领取者标识（Worker id + 时间戳），用于异常恢复时识别过期租约 */
    val ownerLeaseId: String? = null,
    /** 租约过期时间（epoch millis） */
    val leaseExpireAt: Long? = null,
    /** 最近一次错误分类，便于展示与统计 */
    val lastErrorCode: String? = null,
    /** 下次允许重试时间（epoch millis），null 表示立即可用 */
    val nextRetryAt: Long? = null
)
