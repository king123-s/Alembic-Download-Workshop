package com.example.downloadmanager.data.repository

import android.content.Context
import com.example.downloadmanager.data.database.DownloadDao
import com.example.downloadmanager.data.database.DownloadEntity
import com.example.downloadmanager.data.database.SegmentChunkDao
import com.example.downloadmanager.data.stats.StatsStore
import com.example.downloadmanager.data.storage.DownloadStorageManager
import com.example.downloadmanager.domain.model.DownloadStatus
import com.example.downloadmanager.domain.model.DownloadTask
import com.example.downloadmanager.domain.model.EngineMode
import com.example.downloadmanager.domain.model.StorageType
import com.example.downloadmanager.domain.model.TaskPriority
import com.example.downloadmanager.domain.repository.CreateTaskResult
import com.example.downloadmanager.domain.repository.DownloadRepository
import com.example.downloadmanager.util.FileNameUtils
import com.example.downloadmanager.worker.DownloadControl
import com.example.downloadmanager.worker.DownloadQueue
import com.example.downloadmanager.worker.DownloadRecoveryManager
import com.example.downloadmanager.worker.DownloadScheduler
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 下载仓库实现：协调 Room（业务状态唯一来源）、[DownloadQueue]（并发控制 + 调度）与 [DownloadControl]（暂停/取消信号）。
 *
 * 约定：
 * - 所有会改变任务归属/状态的操作都在 [mutex] 内串行执行，避免"双击下载""并发恢复/取消"产生重复调度；
 * - 真正让 Worker 跑起来/停下来的动作都交给 [DownloadScheduler]（WorkManager），这里从不直接操作下载线程。
 */
@Singleton
class DownloadRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: DownloadDao,
    private val chunkDao: SegmentChunkDao,
    private val scheduler: DownloadScheduler,
    private val queue: DownloadQueue,
    private val control: DownloadControl,
    private val recoveryManager: DownloadRecoveryManager,
    private val storageManager: DownloadStorageManager,
    private val statsStore: StatsStore
) : DownloadRepository {

    private val mutex = Mutex()

    override fun observeTasks(): Flow<List<DownloadTask>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeHistory(
        statuses: List<DownloadStatus>?,
        startMs: Long?,
        endMs: Long?
    ): Flow<List<DownloadTask>> =
        dao.observeHistory(statuses, startMs, endMs).map { list -> list.map { it.toDomain() } }

    // ---------------------------------------------------------------------------------------------
    // 创建
    // ---------------------------------------------------------------------------------------------

    override suspend fun createTask(url: String, fileName: String?): CreateTaskResult = withContext(Dispatchers.IO) {
        val trimmedUrl = url.trim()
        if (trimmedUrl.isEmpty()) return@withContext CreateTaskResult.Invalid("请输入下载地址")

        val parsed = trimmedUrl.toHttpUrlOrNull()
            ?: return@withContext CreateTaskResult.Invalid("下载地址格式不正确")
        if (parsed.scheme != "http" && parsed.scheme != "https") {
            return@withContext CreateTaskResult.Invalid("仅支持 http / https 链接")
        }

        try {
            mutex.withLock {
                val tempDir = storageManager.tempDir()
                val storageType = storageManager.currentStorageType()
                val finalDir = if (storageType == StorageType.PUBLIC) storageManager.publicDownloadDir() else tempDir
                val baseName = FileNameUtils.resolveBaseName(fileName, trimmedUrl)
                // 唯一文件名同时避开：数据库已有任务名、目录中已存在的最终文件、已存在的 .part 临时文件
                val reserved = dao.getAllFileNames().toSet()
                val uniqueName = FileNameUtils.resolveUniqueName(finalDir, baseName, reserved)
                // 最终文件名先按扩展名推断 MIME 类型，探测阶段会再以 Content-Type 覆盖
                val mimeType = inferMimeType(uniqueName)

                val now = System.currentTimeMillis()
                val filePath = if (storageType == StorageType.PUBLIC) {
                    File(finalDir, uniqueName).absolutePath
                } else {
                    "${storageManager.displayName()}/$uniqueName"
                }
                val entity = DownloadEntity(
                    url = trimmedUrl,
                    fileName = uniqueName,
                    filePath = filePath,
                    tempFilePath = File(tempDir, "$uniqueName.part").absolutePath,
                    status = DownloadStatus.PENDING,
                    totalBytes = -1L,
                    downloadedBytes = 0L,
                    progress = 0,
                    createdAt = now,
                    updatedAt = now,
                    errorMessage = null,
                    etag = null,
                    storageType = storageType,
                    mimeType = mimeType
                )
                val id = dao.insert(entity)
                statsStore.onTaskCreated()
                // PENDING → QUEUED → (有空闲槽位) DOWNLOADING，并创建 WorkRequest
                queue.promoteQueued()
                CreateTaskResult.Success(id)
            }
        } catch (t: Throwable) {
            CreateTaskResult.Failed(t.message ?: "创建任务失败")
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 暂停
    // ---------------------------------------------------------------------------------------------

    override suspend fun pause(id: Long) {
        val task = dao.getById(id) ?: return
        when (task.status) {
            DownloadStatus.DOWNLOADING -> {
                // 1. 通知 Worker 在下一个缓冲区边界停下（不 cancel Work）
                control.requestPause(id)
                // 2. 等待 Worker 完成"flush + 关闭流 + 写数据库 PAUSED + 释放槽位"
                val acknowledged = control.awaitPauseAck(id, PAUSE_ACK_TIMEOUT_MS)
                if (!acknowledged) {
                    // 兜底：Worker 阻塞在网络读取上未及时响应（例如连接僵死）→ 先落库 PAUSED，再强制终止
                    mutex.withLock {
                        val latest = dao.getById(id) ?: return@withLock
                        if (latest.status == DownloadStatus.DOWNLOADING) {
                            val downloaded = reliableDownloaded(latest)
                            dao.markPaused(id, downloaded, progressOf(downloaded, latest.totalBytes), System.currentTimeMillis())
                            scheduler.cancel(id)
                            control.cancelAll(id)
                            control.clearPause(id)
                            queue.promoteQueued()
                        }
                    }
                }
            }

            DownloadStatus.QUEUED, DownloadStatus.PENDING -> {
                mutex.withLock {
                    val expected = task.status
                    dao.transition(id, expected, DownloadStatus.PAUSED, System.currentTimeMillis())
                }
            }

            else -> Unit
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 继续
    // ---------------------------------------------------------------------------------------------

    override suspend fun resume(id: Long) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val task = dao.getById(id) ?: return@withLock
            if (task.status != DownloadStatus.PAUSED) return@withLock
            val updated = dao.transition(id, DownloadStatus.PAUSED, DownloadStatus.QUEUED, System.currentTimeMillis())
            if (updated > 0) {
                // 旧的 Work 已经在暂停时正常结束；这里的晋升会创建全新的 WorkRequest
                queue.promoteQueued()
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 取消
    // ---------------------------------------------------------------------------------------------

    override suspend fun cancel(id: Long) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val task = dao.getById(id) ?: return@withLock
            if (task.status == DownloadStatus.COMPLETED) return@withLock

            // 1. 先把业务状态写成 CANCELLED：Worker 无论通过 IOException 还是 CancellationException 退出，
            //    看到 CANCELLED 就知道是"取消"而不是"暂停/失败"，不会覆盖状态。
            //    如果任务恰好已完成（COMPLETED），则本次取消不生效，以完成为准。
            val cancelled = dao.cancelIfNotCompleted(id, System.currentTimeMillis())
            if (cancelled == 0) return@withLock
            // 2. 终止调度并中断阻塞中的网络读取
            scheduler.cancel(id)
            control.cancelAll(id)
            control.clearPause(id)
            // 3. 清理临时文件（Worker 侧在退出时还会再清理一次，幂等）
            deleteQuietly(File(task.tempFilePath))
            // 3.1 清理分段 / Chunk 记录
            chunkDao.deleteChunks(id)
            chunkDao.deleteSegments(id)
            // 4. 释放出来的槽位立即分配给排队任务
            queue.promoteQueued()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 重试
    // ---------------------------------------------------------------------------------------------

    override suspend fun retry(id: Long) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val task = dao.getById(id) ?: return@withLock
            if (task.status != DownloadStatus.FAILED && task.status != DownloadStatus.CANCELLED) return@withLock
            // FAILED 的临时文件仍然保留 → Worker 会用 Range 从断点续传；CANCELLED 的临时文件已清理 → 从头下载
            val updated = dao.transition(id, task.status, DownloadStatus.QUEUED, System.currentTimeMillis())
            if (updated > 0) {
                queue.promoteQueued()
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 删除
    // ---------------------------------------------------------------------------------------------

    override suspend fun delete(id: Long, deleteFiles: Boolean) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val task = dao.getById(id) ?: return@withLock
            // 1. 先终止执行与信号，让 Worker 停止写入（Worker 的条件更新在记录删除后全部失效）
            scheduler.cancel(id)
            control.cancelAll(id)
            control.clearPause(id)

            // 2. 先处理磁盘文件，再删数据库记录，保证「记录删除成功 → 文件必然已处理完」的一致顺序。
            //    未完成的临时文件是中间产物，删除任务记录后无法再续传，始终清理。
            deleteQuietly(File(task.tempFilePath))
            if (deleteFiles) {
                when (task.storageType) {
                    StorageType.PUBLIC -> {
                        if (task.filePath.isNotBlank()) {
                            val finalFile = File(task.filePath)
                            if (finalFile.exists() && !finalFile.delete()) {
                                throw IOException("删除本地文件失败：${finalFile.name}")
                            }
                        }
                    }
                    StorageType.SAF -> {
                        task.finalUri?.let { raw ->
                            val uri = android.net.Uri.parse(raw)
                            if (uri.scheme == "content" &&
                                !context.contentResolver.delete(uri, null, null).let { it > 0 }
                            ) {
                                // 删除失败（文件可能已被移动/删除）：记录已删但磁盘残留的风险较低，仍继续删除记录
                            }
                        }
                    }
                }
            }

            // 3. 文件处理完成后删除任务记录与分段数据
            dao.deleteById(id)
            chunkDao.deleteChunks(id)
            chunkDao.deleteSegments(id)
            queue.promoteQueued()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 优先级 / 立即下载
    // ---------------------------------------------------------------------------------------------

    override suspend fun setPriority(id: Long, priority: TaskPriority) = withContext(Dispatchers.IO) {
        mutex.withLock {
            dao.updatePriority(id, priority, System.currentTimeMillis())
            queue.promoteQueued()
        }
    }

    override suspend fun immediateDownload(id: Long) = setPriority(id, TaskPriority.HIGH)

    // ---------------------------------------------------------------------------------------------
    // 全部暂停 / 全部恢复
    // ---------------------------------------------------------------------------------------------

    override suspend fun pauseAll() = withContext(Dispatchers.IO) {
        val targets = dao.getAll().filter {
            it.status == DownloadStatus.DOWNLOADING ||
                it.status == DownloadStatus.QUEUED ||
                it.status == DownloadStatus.PENDING
        }
        for (task in targets) {
            pause(task.id)
        }
    }

    override suspend fun resumeAll() = withContext(Dispatchers.IO) {
        val targets = dao.getAll().filter { it.status == DownloadStatus.PAUSED }
        for (task in targets) {
            resume(task.id)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 对账（App 启动 / 回到前台时调用）
    // ---------------------------------------------------------------------------------------------

    override suspend fun reconcile() = withContext(Dispatchers.IO) {
        mutex.withLock {
            recoveryManager.recover()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 内部工具
    // ---------------------------------------------------------------------------------------------

    /** 根据文件扩展名推断 MIME 类型（探测阶段会用 Content-Type 覆盖）；未知返回 null */
    private fun inferMimeType(fileName: String): String? {
        val ext = fileName.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        if (ext.isEmpty()) return null
        return android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
    }

    private fun deleteQuietly(file: File) {
        runCatching { if (file.exists()) file.delete() }
    }

    /**
     * 可靠的已下载字节数：多连接引擎预分配临时文件后，文件长度不能反映真实进度，
     * 改用 Chunk 已落盘字节之和；单连接路径用临时文件长度。
     */
    private suspend fun reliableDownloaded(task: DownloadEntity): Long =
        if (task.engineMode == EngineMode.MULTI_RANGE) {
            chunkDao.sumDownloadedBytes(task.id) ?: 0L
        } else {
            File(task.tempFilePath).let { if (it.exists()) it.length() else 0L }
        }

    private fun progressOf(downloaded: Long, total: Long): Int =
        if (total > 0L) ((downloaded * 100) / total).toInt().coerceIn(0, 100) else 0

    companion object {
        /** 等待 Worker 确认暂停的最长时间；超时则走兜底：先写 PAUSED 再强制终止 Work */
        private const val PAUSE_ACK_TIMEOUT_MS = 3000L
    }
}

internal fun DownloadEntity.toDomain(): DownloadTask = DownloadTask(
    id = id,
    url = url,
    fileName = fileName,
    filePath = filePath,
    tempFilePath = tempFilePath,
    status = status,
    totalBytes = totalBytes,
    downloadedBytes = downloadedBytes,
    progress = progress,
    createdAt = createdAt,
    updatedAt = updatedAt,
    errorMessage = errorMessage,
    etag = etag,
    supportsRange = supportsRange,
    engineMode = engineMode,
    schedulerMode = schedulerMode,
    segmentCount = segmentCount,
    activeConnections = activeConnections,
    maxConnections = maxConnections,
    priority = priority,
    checksumSha256 = checksumSha256,
    startedAt = startedAt,
    completedAt = completedAt,
    activeTimeMs = activeTimeMs,
    peakSpeedBps = peakSpeedBps,
    finalUri = finalUri,
    storageType = storageType,
    mimeType = mimeType
)
