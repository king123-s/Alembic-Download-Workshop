package com.example.downloadmanager.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.downloadmanager.domain.model.DownloadStatus
import com.example.downloadmanager.domain.model.EngineMode
import com.example.downloadmanager.domain.model.SchedulerMode
import com.example.downloadmanager.domain.model.StorageType
import com.example.downloadmanager.domain.model.TaskPriority
import kotlinx.coroutines.flow.Flow

/**
 * 下载任务 DAO。
 *
 * 所有"状态迁移"都使用带条件的 UPDATE（WHERE status = ...）并返回受影响行数：
 * 如果返回 0，说明状态已被其他操作（取消/暂停/删除）改变，调用方必须放弃后续写入。
 * 这样可以避免 Worker、暂停/取消操作并发写库时出现状态回退或"复活"。
 */
@Dao
interface DownloadDao {

    @Query("SELECT * FROM download_tasks ORDER BY createdAt DESC, id DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM download_tasks WHERE id = :id")
    suspend fun getById(id: Long): DownloadEntity?

    @Query("SELECT * FROM download_tasks")
    suspend fun getAll(): List<DownloadEntity>

    @Query("SELECT * FROM download_tasks WHERE status = :status ORDER BY createdAt ASC, id ASC")
    suspend fun getByStatus(status: DownloadStatus): List<DownloadEntity>

    @Query(
        "SELECT * FROM download_tasks WHERE status = :status " +
            "ORDER BY CASE priority WHEN 'HIGH' THEN 0 WHEN 'NORMAL' THEN 1 ELSE 2 END ASC, createdAt ASC, id ASC LIMIT 1"
    )
    suspend fun getFirstByStatus(status: DownloadStatus): DownloadEntity?

    @Query("SELECT COUNT(*) FROM download_tasks WHERE status = :status")
    suspend fun countByStatus(status: DownloadStatus): Int

    /**
     * 历史档案查询：按状态集合 + 创建时间范围组合筛选，按创建时间倒序。
     * statuses 为空时表示不限制状态；startMs / endMs 为 null 时表示不限时间。
     * 只读查询，不改变任何任务状态。
     */
    @Query(
        "SELECT * FROM download_tasks " +
            "WHERE (:statuses IS NULL OR status IN (:statuses)) " +
            "AND (:startMs IS NULL OR createdAt >= :startMs) " +
            "AND (:endMs IS NULL OR createdAt < :endMs) " +
            "ORDER BY createdAt DESC, id DESC"
    )
    fun observeHistory(
        statuses: List<DownloadStatus>?,
        startMs: Long?,
        endMs: Long?
    ): Flow<List<DownloadEntity>>

    /** 历史档案总数（与 observeHistory 使用完全相同的筛选条件，用于标题栏计数） */
    @Query(
        "SELECT COUNT(*) FROM download_tasks " +
            "WHERE (:statuses IS NULL OR status IN (:statuses)) " +
            "AND (:startMs IS NULL OR createdAt >= :startMs) " +
            "AND (:endMs IS NULL OR createdAt < :endMs)"
    )
    fun observeHistoryCount(
        statuses: List<DownloadStatus>?,
        startMs: Long?,
        endMs: Long?
    ): Flow<Int>

    @Query("SELECT fileName FROM download_tasks")
    suspend fun getAllFileNames(): List<String>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: DownloadEntity): Long

    @Query("DELETE FROM download_tasks WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    /** 条件状态迁移：仅当当前状态为 expectedStatus 时才更新，并清空错误信息。返回受影响行数 */
    @Query(
        "UPDATE download_tasks SET status = :newStatus, errorMessage = NULL, updatedAt = :now " +
            "WHERE id = :id AND status = :expectedStatus"
    )
    suspend fun transition(id: Long, expectedStatus: DownloadStatus, newStatus: DownloadStatus, now: Long): Int

    /**
     * 取消：把任务置为 CANCELLED（除非它已经是 COMPLETED —— 完成与取消同时发生时以完成为准，
     * 这样不会出现"状态是已取消但最终文件其实完整存在"的不一致）。返回受影响行数。
     */
    @Query("UPDATE download_tasks SET status = 'CANCELLED', updatedAt = :now WHERE id = :id AND status != 'COMPLETED'")
    suspend fun cancelIfNotCompleted(id: Long, now: Long): Int

    /** 下载中的进度节流更新：只有仍处于 DOWNLOADING 的任务才会被更新，同时合并峰值速度 */
    @Query(
        "UPDATE download_tasks SET downloadedBytes = :downloadedBytes, totalBytes = :totalBytes, " +
            "progress = :progress, peakSpeedBps = MAX(peakSpeedBps, :peakSpeedBps), updatedAt = :now " +
            "WHERE id = :id AND status = 'DOWNLOADING'"
    )
    suspend fun updateProgressIfDownloading(
        id: Long,
        downloadedBytes: Long,
        totalBytes: Long,
        progress: Int,
        peakSpeedBps: Long,
        now: Long
    ): Int

    /** 206 续传时写回从 Content-Range 得知的 total / etag（不改变 downloadedBytes） */
    @Query(
        "UPDATE download_tasks SET totalBytes = :totalBytes, etag = :etag, updatedAt = :now " +
            "WHERE id = :id AND status = 'DOWNLOADING'"
    )
    suspend fun updateMetaIfDownloading(id: Long, totalBytes: Long, etag: String?, now: Long): Int

    /** 服务器返回 200 / 不可信的 206 时：进度清零并记录新的总大小与 ETag */
    @Query(
        "UPDATE download_tasks SET downloadedBytes = 0, progress = 0, totalBytes = :totalBytes, etag = :etag, " +
            "updatedAt = :now WHERE id = :id AND status = 'DOWNLOADING'"
    )
    suspend fun resetForRestart(id: Long, totalBytes: Long, etag: String?, now: Long): Int

    /** 暂停落库：DOWNLOADING 或 PAUSED（暂停兜底路径重复写入）都可以更新 */
    @Query(
        "UPDATE download_tasks SET status = 'PAUSED', downloadedBytes = :downloadedBytes, progress = :progress, " +
            "errorMessage = NULL, updatedAt = :now WHERE id = :id AND status IN ('DOWNLOADING', 'PAUSED')"
    )
    suspend fun markPaused(id: Long, downloadedBytes: Long, progress: Int, now: Long): Int

    /** 失败落库：仅 DOWNLOADING 可以转为 FAILED（已被取消/删除的任务不会被覆盖） */
    @Query(
        "UPDATE download_tasks SET status = 'FAILED', downloadedBytes = :downloadedBytes, progress = :progress, " +
            "errorMessage = :errorMessage, updatedAt = :now WHERE id = :id AND status = 'DOWNLOADING'"
    )
    suspend fun markFailedIfDownloading(
        id: Long,
        downloadedBytes: Long,
        progress: Int,
        errorMessage: String,
        now: Long
    ): Int

    /** 完成落库：DOWNLOADING 或 PAUSED（暂停请求与下载完成几乎同时发生的极端情况）都可以转为 COMPLETED */
    @Query(
        "UPDATE download_tasks SET status = 'COMPLETED', fileName = :fileName, filePath = :filePath, " +
            "finalUri = :finalUri, storageType = :storageType, mimeType = :mimeType, " +
            "downloadedBytes = :downloadedBytes, totalBytes = :totalBytes, progress = 100, errorMessage = NULL, " +
            "checksumSha256 = :checksumSha256, completedAt = :now, updatedAt = :now " +
            "WHERE id = :id AND status IN ('DOWNLOADING', 'PAUSED')"
    )
    suspend fun markCompleted(
        id: Long,
        fileName: String,
        filePath: String,
        finalUri: String?,
        storageType: StorageType,
        mimeType: String?,
        downloadedBytes: Long,
        totalBytes: Long,
        checksumSha256: String?,
        now: Long
    ): Int

    /** 对账时发现"最终文件已存在但数据库状态仍是 DOWNLOADING"的修复 */
    @Query(
        "UPDATE download_tasks SET status = 'COMPLETED', progress = 100, " +
            "downloadedBytes = CASE WHEN totalBytes > 0 THEN totalBytes ELSE downloadedBytes END, " +
            "updatedAt = :now WHERE id = :id"
    )
    suspend fun markCompletedFromReconcile(id: Long, now: Long): Int

    /** 记录任务首次开始执行时间（仅在尚未记录时写入，暂停恢复不覆盖） */
    @Query("UPDATE download_tasks SET startedAt = :now WHERE id = :id AND startedAt IS NULL")
    suspend fun markStarted(id: Long, now: Long): Int

    /** 累加活动下载耗时（毫秒） */
    @Query("UPDATE download_tasks SET activeTimeMs = activeTimeMs + :deltaMs WHERE id = :id")
    suspend fun addActiveTime(id: Long, deltaMs: Long): Int

    // ---------------------------------------------------------------------------------------------
    // 多连接引擎相关
    // ---------------------------------------------------------------------------------------------

    /** 多连接准入后写入计划信息（仅 DOWNLOADING 时生效） */
    @Query(
        "UPDATE download_tasks SET supportsRange = 1, strongEtag = :strongEtag, lastModified = :lastModified, " +
            "finalUrl = :finalUrl, engineMode = :engineMode, schedulerMode = :schedulerMode, " +
            "segmentCount = :segmentCount, maxConnections = :maxConnections, totalBytes = :totalBytes, " +
            "updatedAt = :now WHERE id = :id AND status = 'DOWNLOADING'"
    )
    suspend fun markPlanInfo(
        id: Long,
        strongEtag: String?,
        lastModified: String?,
        finalUrl: String?,
        engineMode: EngineMode,
        schedulerMode: SchedulerMode,
        segmentCount: Int,
        maxConnections: Int,
        totalBytes: Long,
        now: Long
    ): Int

    /** 引擎进度节流更新：字节数 + 进度 + 活跃连接数 + 峰值速度（仅 DOWNLOADING 时生效） */
    @Query(
        "UPDATE download_tasks SET downloadedBytes = :downloadedBytes, totalBytes = :totalBytes, " +
            "progress = :progress, activeConnections = :activeConnections, " +
            "peakSpeedBps = MAX(peakSpeedBps, :peakSpeedBps), updatedAt = :now " +
            "WHERE id = :id AND status = 'DOWNLOADING'"
    )
    suspend fun updateEngineProgress(
        id: Long,
        downloadedBytes: Long,
        totalBytes: Long,
        progress: Int,
        activeConnections: Int,
        peakSpeedBps: Long,
        now: Long
    ): Int

    /** 任务结束/暂停/失败时把活跃连接数归零 */
    @Query(
        "UPDATE download_tasks SET activeConnections = 0 WHERE id = :id"
    )
    suspend fun clearActiveConnections(id: Long): Int

    /** 探测到 Range 不可用或资源变化时，把引擎模式退回 SINGLE */
    @Query(
        "UPDATE download_tasks SET engineMode = 'SINGLE', supportsRange = :supportsRange, " +
            "segmentCount = 0, maxConnections = 1, activeConnections = 0, updatedAt = :now WHERE id = :id"
    )
    suspend fun markEngineSingle(id: Long, supportsRange: Boolean, now: Long): Int

    /** 调整排队任务优先级（仅 QUEUED / PENDING 可改，运行中/已结束的不动） */
    @Query(
        "UPDATE download_tasks SET priority = :priority, updatedAt = :now " +
            "WHERE id = :id AND status IN ('QUEUED', 'PENDING')"
    )
    suspend fun updatePriority(id: Long, priority: TaskPriority, now: Long): Int
}
