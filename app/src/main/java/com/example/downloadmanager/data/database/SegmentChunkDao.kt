package com.example.downloadmanager.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.example.downloadmanager.domain.model.ChunkStatus
import kotlinx.coroutines.flow.Flow

/**
 * Segment / Chunk 持久化 DAO。
 *
 * Chunk 领取（claim）使用单条带条件 UPDATE 的原子语义：
 * `WHERE status = 'PENDING' AND (nextRetryAt IS NULL OR nextRetryAt <= :now)`，
 * 受影响行数为 0 表示已被其他连接抢先领取，调用方需要重新选择。
 */
@Dao
interface SegmentChunkDao {

    // ---------- Segment ----------

    @Insert
    suspend fun insertSegment(segment: DownloadSegmentEntity): Long

    @Query("SELECT * FROM download_segments WHERE taskId = :taskId ORDER BY segmentIndex ASC")
    suspend fun getSegments(taskId: Long): List<DownloadSegmentEntity>

    @Query("SELECT * FROM download_segments WHERE taskId = :taskId ORDER BY segmentIndex ASC")
    fun observeSegments(taskId: Long): Flow<List<DownloadSegmentEntity>>

    @Query("DELETE FROM download_segments WHERE taskId = :taskId")
    suspend fun deleteSegments(taskId: Long): Int

    // ---------- Chunk ----------

    @Insert
    suspend fun insertChunks(chunks: List<DownloadChunkEntity>)

    @Query("SELECT * FROM download_chunks WHERE taskId = :taskId ORDER BY chunkIndex ASC")
    suspend fun getChunks(taskId: Long): List<DownloadChunkEntity>

    @Query("SELECT * FROM download_chunks WHERE taskId = :taskId ORDER BY chunkIndex ASC")
    fun observeChunks(taskId: Long): Flow<List<DownloadChunkEntity>>

    @Query("DELETE FROM download_chunks WHERE taskId = :taskId")
    suspend fun deleteChunks(taskId: Long): Int

    /** 进程死亡/重新进入下载后，把遗留的 RUNNING 与 FAILED Chunk 回收为 PENDING（保留已写字节，租约失效） */
    @Query(
        "UPDATE download_chunks SET status = 'PENDING', ownerLeaseId = NULL, leaseExpireAt = NULL " +
            "WHERE taskId = :taskId AND status IN ('RUNNING', 'FAILED')"
    )
    suspend fun resetRecoverableChunks(taskId: Long): Int

    /** 原子领取：PENDING → RUNNING，并写入租约。返回受影响行数（1 成功，0 已被抢） */
    @Query(
        "UPDATE download_chunks SET status = 'RUNNING', ownerLeaseId = :leaseId, " +
            "leaseExpireAt = :expireAt " +
            "WHERE id = :chunkId AND status = 'PENDING' AND (nextRetryAt IS NULL OR nextRetryAt <= :now)"
    )
    suspend fun claimChunk(chunkId: Long, leaseId: String, expireAt: Long, now: Long): Int

    /** 领取当前 Segment 队列中的下一个可执行 Chunk（Work Stealing 的"本地队列"） */
    @Query(
        "SELECT * FROM download_chunks WHERE segmentId = :segmentId AND status = 'PENDING' " +
            "AND (nextRetryAt IS NULL OR nextRetryAt <= :now) ORDER BY chunkIndex ASC LIMIT 1"
    )
    suspend fun nextPendingInSegment(segmentId: Long, now: Long): DownloadChunkEntity?

    /** Work Stealing：领取待处理字节数最多（且重试冷却已结束）的 Segment 的 Chunk */
    @Query(
        "SELECT * FROM download_chunks WHERE taskId = :taskId AND status = 'PENDING' " +
            "AND (nextRetryAt IS NULL OR nextRetryAt <= :now) " +
            "ORDER BY (endExclusive - startByte) DESC, chunkIndex ASC LIMIT 1"
    )
    suspend fun stealableChunk(taskId: Long, now: Long): DownloadChunkEntity?

    /** 顺序策略：领取文件偏移最小的待处理 Chunk */
    @Query(
        "SELECT * FROM download_chunks WHERE taskId = :taskId AND status = 'PENDING' " +
            "AND (nextRetryAt IS NULL OR nextRetryAt <= :now) ORDER BY startByte ASC, chunkIndex ASC LIMIT 1"
    )
    suspend fun nextInOrderChunk(taskId: Long, now: Long): DownloadChunkEntity?

    @Query(
        "UPDATE download_chunks SET status = 'COMPLETED', downloadedBytes = :downloadedBytes, " +
            "ownerLeaseId = NULL, leaseExpireAt = NULL, lastErrorCode = NULL WHERE id = :chunkId"
    )
    suspend fun markChunkCompleted(chunkId: Long, downloadedBytes: Long): Int

    @Query(
        "UPDATE download_chunks SET status = 'FAILED', ownerLeaseId = NULL, leaseExpireAt = NULL, " +
            "lastErrorCode = :errorCode, nextRetryAt = :nextRetryAt WHERE id = :chunkId"
    )
    suspend fun markChunkFailed(chunkId: Long, errorCode: String, nextRetryAt: Long?): Int

    /** 把失败 Chunk 重新放回待处理队列（retryCount + 1） */
    @Query(
        "UPDATE download_chunks SET status = 'PENDING', ownerLeaseId = NULL, leaseExpireAt = NULL, " +
            "retryCount = retryCount + 1, lastErrorCode = NULL, nextRetryAt = NULL WHERE id = :chunkId"
    )
    suspend fun requeueChunk(chunkId: Long): Int

    /** 节流写入 Chunk 已落盘字节数 */
    @Query("UPDATE download_chunks SET downloadedBytes = :downloadedBytes WHERE id = :chunkId")
    suspend fun updateChunkProgress(chunkId: Long, downloadedBytes: Long): Int

    /** 保守重置不可靠 Chunk：进度清零并回到 PENDING（恢复扫描时使用） */
    @Query(
        "UPDATE download_chunks SET downloadedBytes = 0, status = 'PENDING', ownerLeaseId = NULL, " +
            "leaseExpireAt = NULL, lastErrorCode = NULL, nextRetryAt = NULL WHERE id = :chunkId"
    )
    suspend fun resetChunk(chunkId: Long): Int

    /** 汇总某任务所有 Chunk 已落盘字节数（无 Chunk 时返回 null） */
    @Query("SELECT SUM(downloadedBytes) FROM download_chunks WHERE taskId = :taskId")
    suspend fun sumDownloadedBytes(taskId: Long): Long?

    @Query("SELECT COUNT(*) FROM download_chunks WHERE taskId = :taskId")
    suspend fun totalChunkCount(taskId: Long): Int

    @Query("SELECT COUNT(*) FROM download_chunks WHERE taskId = :taskId AND status = 'COMPLETED'")
    suspend fun completedChunkCount(taskId: Long): Int

    @Query(
        "SELECT SUM(endExclusive - startByte) FROM download_chunks " +
            "WHERE taskId = :taskId AND status = :status"
    )
    suspend fun pendingBytes(taskId: Long, status: ChunkStatus): Long?
}
