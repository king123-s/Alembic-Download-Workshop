package com.example.downloadmanager.domain.repository

import com.example.downloadmanager.domain.model.DownloadStatus
import com.example.downloadmanager.domain.model.DownloadTask
import com.example.downloadmanager.domain.model.TaskPriority
import kotlinx.coroutines.flow.Flow

/** 创建任务的三种结果：成功 / 输入不合法（带原因）/ 其他失败（带原因） */
sealed interface CreateTaskResult {
    data class Success(val taskId: Long) : CreateTaskResult
    data class Invalid(val message: String) : CreateTaskResult
    data class Failed(val message: String) : CreateTaskResult
}

/**
 * 下载仓库：协调 Room 持久化、并发队列与 WorkManager 调度。
 * 所有状态变更都以数据库中的业务状态为准，WorkManager 只负责"让 Worker 在合适的时机跑起来"。
 */
interface DownloadRepository {

    /** 观察全部任务，按创建时间倒序 */
    fun observeTasks(): Flow<List<DownloadTask>>

    /**
     * 观察历史档案：按状态集合与创建时间范围组合筛选（只读）。
     * statuses 为 null 表示不限状态；startMs / endMs 为 null 表示不限时间。
     */
    fun observeHistory(
        statuses: List<DownloadStatus>?,
        startMs: Long?,
        endMs: Long?
    ): Flow<List<DownloadTask>>

    /** 校验输入、分配唯一文件名并创建任务（自动入队 / 分配并发槽位） */
    suspend fun createTask(url: String, fileName: String?): CreateTaskResult

    /** 暂停：DOWNLOADING → 通知 Worker 落盘并写 PAUSED 后退出；QUEUED → 直接 PAUSED */
    suspend fun pause(id: Long)

    /** 继续：PAUSED → QUEUED →（有空闲槽位时）DOWNLOADING，并创建新的 WorkRequest */
    suspend fun resume(id: Long)

    /** 取消：终止下载、清理临时文件、状态置 CANCELLED */
    suspend fun cancel(id: Long)

    /** 重试：FAILED / CANCELLED → QUEUED →（有空闲槽位时）DOWNLOADING */
    suspend fun retry(id: Long)

    /**
     * 删除：取消调度、删除数据库记录，并清理临时 `.part` 文件。
     *
     * @param deleteFiles 为 true 时同时删除已下载的最终文件；为 false 时仅删除任务记录（保留最终文件）。
     *                    临时文件无论何时都会被清理（它是未完成的中间产物，任务记录删除后无法再续传）。
     */
    suspend fun delete(id: Long, deleteFiles: Boolean)

    /** 调整排队任务优先级（仅 QUEUED / PENDING 生效） */
    suspend fun setPriority(id: Long, priority: TaskPriority)

    /** 立即下载：把排队任务提升为高优先级 */
    suspend fun immediateDownload(id: Long)

    /** 暂停全部活动任务（下载中 / 排队 / 等待） */
    suspend fun pauseAll()

    /** 恢复全部已暂停任务 */
    suspend fun resumeAll()

    /** 启动时对账：修复进程被杀/异常退出后遗留的 DOWNLOADING/PENDING 状态，并补足并发槽位 */
    suspend fun reconcile()
}
