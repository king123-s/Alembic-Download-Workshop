package com.example.downloadmanager.worker

import com.example.downloadmanager.data.database.DownloadDao
import com.example.downloadmanager.data.settings.SettingsStore
import com.example.downloadmanager.domain.model.DownloadStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 业务层下载队列 / 并发控制（@Singleton）。
 *
 * WorkManager 自带的调度只是"在满足约束时运行 Worker"，并不保证业务上的最大并发数。
 * 因此并发限制在这里实现，规则只有一条：
 *
 *   数据库中 status = DOWNLOADING 的任务数量，就是"占用并发槽位"的数量；上限 [MAX_CONCURRENT_DOWNLOADS]。
 *
 * 所有 "进入/离开 DOWNLOADING" 的迁移都在本类的 [mutex] 内完成（本进程内串行），
 * 并且使用带条件的 UPDATE（QUEUED → DOWNLOADING 必须当前状态确实是 QUEUED）防止重复晋升同一个任务。
 * 每次状态释放（完成 / 失败 / 暂停 / 取消 / 恢复失败）后都会调用 [promoteQueued]，
 * 按创建时间顺序把 QUEUED 任务晋升为 DOWNLOADING 并创建新的 WorkRequest。
 */
@Singleton
class DownloadQueue @Inject constructor(
    private val dao: DownloadDao,
    private val scheduler: DownloadScheduler,
    private val settingsStore: SettingsStore
) {

    private val mutex = Mutex()

    /**
     * 把 PENDING 任务转入 QUEUED，并在有空闲槽位时把队首 QUEUED 任务晋升为 DOWNLOADING 并入队。
     * 幂等：可以任意次数调用，不会重复调度同一任务。
     */
    suspend fun promoteQueued() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val now = System.currentTimeMillis()
            // PENDING 是创建过程中的瞬时状态：统一转为 QUEUED 后再参与晋升
            dao.getByStatus(DownloadStatus.PENDING).forEach { pending ->
                dao.transition(pending.id, DownloadStatus.PENDING, DownloadStatus.QUEUED, now)
            }

            while (true) {
                val running = dao.countByStatus(DownloadStatus.DOWNLOADING)
                if (running >= settingsStore.settings().maxConcurrentTasks) break

                val next = dao.getFirstByStatus(DownloadStatus.QUEUED) ?: break
                val promoted = dao.transition(next.id, DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING, now)
                if (promoted == 0) continue // 状态已被其他操作改变，重新扫描
                // 记录首次实际开始执行时间（暂停恢复不会覆盖）
                dao.markStarted(next.id, now)

                if (!enqueueWithRetry(next.id)) {
                    // 无法真正入队（极少见）：回滚状态释放槽位，避免任务永久停在 DOWNLOADING 却无人执行
                    dao.transition(next.id, DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED, System.currentTimeMillis())
                    break
                }
            }
        }
    }

    /**
     * 入队并确认 WorkManager 真的接受了本次请求。
     * 使用 KEEP 策略时，如果同名旧 Work 尚未被 WorkManager 标记结束（例如上一轮刚返回 Result 的瞬间用户立刻点了重试），
     * 本次请求会被静默忽略；因此这里通过 requestId 校验，被忽略时短暂等待后重试。
     */
    private suspend fun enqueueWithRetry(taskId: Long): Boolean {
        repeat(ENQUEUE_ATTEMPTS) {
            val requestId = scheduler.enqueue(taskId)
            if (scheduler.isWorkRecorded(requestId)) return true
            delay(ENQUEUE_RETRY_DELAY_MS)
        }
        return false
    }

    companion object {
        /** 默认最多同时执行 2 个下载任务（运行时以用户设置为准） */
        const val DEFAULT_MAX_CONCURRENT = 2
        private const val ENQUEUE_ATTEMPTS = 5
        private const val ENQUEUE_RETRY_DELAY_MS = 200L
    }
}
