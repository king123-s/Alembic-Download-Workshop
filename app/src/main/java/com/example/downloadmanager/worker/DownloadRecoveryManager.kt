package com.example.downloadmanager.worker

import android.content.Context
import android.os.Environment
import android.util.Log
import com.example.downloadmanager.data.database.DownloadDao
import com.example.downloadmanager.data.database.DownloadEntity
import com.example.downloadmanager.data.database.SegmentChunkDao
import com.example.downloadmanager.domain.model.DownloadStatus
import com.example.downloadmanager.domain.model.EngineMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 下载恢复管理器：应用启动/回到前台时对账 Room 任务、WorkManager 实际任务、
 * 临时文件、最终文件与 Chunk 记录的一致性。
 *
 * - 进程死亡后遗留的 RUNNING/FAILED Chunk 回收为 PENDING（保留已写字节）；
 * - 校验 Chunk 非法进度（越界/负值），保守重置不可靠 Chunk；
 * - 最终文件判定：不能仅凭「最终文件存在且临时文件不存在」就标记完成，需核对长度与 Chunk 完成状态；
 * - 孤立临时文件只记录日志、不直接删除，避免误删可恢复数据。
 */
@Singleton
class DownloadRecoveryManager @Inject constructor(
    private val dao: DownloadDao,
    private val chunkDao: SegmentChunkDao,
    private val scheduler: DownloadScheduler,
    private val queue: DownloadQueue,
    @ApplicationContext private val context: Context
) {

    suspend fun recover() = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val tasks = dao.getAll()
        for (task in tasks) {
            recoverTask(task, now)
        }
        cleanOrphanTempFiles(tasks)
        queue.promoteQueued()
    }

    private suspend fun recoverTask(task: DownloadEntity, now: Long) {
        when (task.status) {
            DownloadStatus.DOWNLOADING -> {
                // 仍有未结束的 Work：保持 DOWNLOADING，交给 Worker 继续执行
                if (scheduler.hasUnfinishedWork(task.id)) return
                if (isConfidentlyComplete(task)) {
                    dao.markCompletedFromReconcile(task.id, now)
                } else {
                    chunkDao.resetRecoverableChunks(task.id)
                    validateChunks(task.id)
                    dao.transition(task.id, DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED, now)
                }
            }

            DownloadStatus.PENDING -> {
                dao.transition(task.id, DownloadStatus.PENDING, DownloadStatus.QUEUED, now)
            }

            // 暂停/失败/取消等：也校验 Chunk 一致性，避免恢复时带着损坏进度
            else -> validateChunks(task.id)
        }
    }

    /** 能否确信任务已完成（最终文件存在、长度一致、多连接时 Chunk 全部完成） */
    private suspend fun isConfidentlyComplete(task: DownloadEntity): Boolean {
        val finalFile = File(task.filePath)
        val tempFile = File(task.tempFilePath)
        if (task.filePath.isBlank()) return false
        if (!finalFile.exists() || finalFile.length() <= 0L || tempFile.exists()) return false
        if (task.totalBytes > 0L && finalFile.length() != task.totalBytes) return false
        if (task.engineMode == EngineMode.MULTI_RANGE) {
            val total = chunkDao.totalChunkCount(task.id)
            val done = chunkDao.completedChunkCount(task.id)
            if (total > 0 && done != total) return false
        }
        return true
    }

    /** 校验 Chunk 非法进度：越界 / 负值 / 区间非法 → 保守重置该 Chunk（重新下载） */
    private suspend fun validateChunks(taskId: Long) {
        val chunks = chunkDao.getChunks(taskId)
        if (chunks.isEmpty()) return
        for (c in chunks) {
            val length = c.endExclusive - c.startByte
            if (c.startByte < 0L || c.endExclusive <= c.startByte ||
                c.downloadedBytes < 0L || c.downloadedBytes > length
            ) {
                chunkDao.resetChunk(c.id)
            }
        }
    }

    /** 孤立 `.part` 临时文件：仅删除超过 7 天的陈旧残留，近期文件保留（可能是未入库的可恢复数据） */
    private fun cleanOrphanTempFiles(tasks: List<DownloadEntity>) {
        val validTemp = tasks.mapTo(HashSet()) { File(it.tempFilePath).absolutePath }
        val dir = downloadDir() ?: return
        val parts = dir.listFiles { f -> f.isFile && f.name.endsWith(".part") } ?: return
        val now = System.currentTimeMillis()
        for (part in parts) {
            if (part.absolutePath in validTemp) continue
            val ageMs = now - part.lastModified()
            if (ageMs > ORPHAN_TEMP_MIN_AGE_MS) {
                Log.i(TAG, "清理陈旧孤立临时文件：${part.absolutePath}")
                runCatching { part.delete() }
            } else {
                Log.w(TAG, "发现孤立临时文件（保留待观察）：${part.absolutePath}")
            }
        }
    }

    private fun downloadDir(): File? {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.filesDir, "downloads")
        val dir = File(base, "DownloadManager")
        return if (dir.exists() && dir.isDirectory) dir else null
    }

    companion object {
        private const val TAG = "DownloadRecovery"

        /** 孤立临时文件至少保留 7 天才清理（避免误删尚未入库的可恢复数据） */
        private const val ORPHAN_TEMP_MIN_AGE_MS = 7L * 24 * 60 * 60 * 1000
    }
}
