package com.example.downloadmanager.data.engine

import com.example.downloadmanager.data.database.DownloadChunkEntity
import com.example.downloadmanager.data.database.SegmentChunkDao
import com.example.downloadmanager.domain.model.SchedulerMode
import javax.inject.Inject

/**
 * Chunk 调度器：per-Segment 队列 + 跨队列 Work Stealing。
 *
 * 领取是原子操作（`UPDATE ... WHERE status = 'PENDING'`），受影响行数为 0 说明被其他连接抢先，
 * 调用方需要重新选择。真正的并发安全由 Room/SQLite 单条 UPDATE 保证。
 */
class ChunkScheduler @Inject constructor(
    private val chunkDao: SegmentChunkDao
) {

    /** 每个连接优先从其"主场" Segment 队列领取；为空时跨 Segment 窃取。 */
    suspend fun claim(
        taskId: Long,
        preferredSegmentId: Long,
        mode: SchedulerMode,
        workerId: String,
        now: Long
    ): DownloadChunkEntity? {
        when (mode) {
            SchedulerMode.IN_ORDER -> return claimInOrder(taskId, workerId, now)
            SchedulerMode.HYBRID_SPEED -> {
                claimFromSegment(preferredSegmentId, workerId, now)?.let { return it }
                return steal(taskId, workerId, now)
            }
        }
    }

    private suspend fun claimFromSegment(
        segmentId: Long,
        workerId: String,
        now: Long
    ): DownloadChunkEntity? {
        while (true) {
            val candidate = chunkDao.nextPendingInSegment(segmentId, now) ?: return null
            if (chunkDao.claimChunk(candidate.id, workerId, leaseExpireAt(now), now) > 0) {
                return candidate
            }
        }
    }

    private suspend fun steal(taskId: Long, workerId: String, now: Long): DownloadChunkEntity? {
        while (true) {
            val candidate = chunkDao.stealableChunk(taskId, now) ?: return null
            if (chunkDao.claimChunk(candidate.id, workerId, leaseExpireAt(now), now) > 0) {
                return candidate
            }
        }
    }

    private suspend fun claimInOrder(taskId: Long, workerId: String, now: Long): DownloadChunkEntity? {
        while (true) {
            val candidate = chunkDao.nextInOrderChunk(taskId, now) ?: return null
            if (chunkDao.claimChunk(candidate.id, workerId, leaseExpireAt(now), now) > 0) {
                return candidate
            }
        }
    }

    private fun leaseExpireAt(now: Long): Long = now + LEASE_DURATION_MS

    companion object {
        /** 租约时长：进程死亡后超过该时长的 RUNNING Chunk 会被回收。 */
        private const val LEASE_DURATION_MS = 5L * 60 * 1000
    }
}
