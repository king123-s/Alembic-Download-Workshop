package com.example.downloadmanager.notification

import com.example.downloadmanager.data.database.DownloadDao
import com.example.downloadmanager.data.database.DownloadEntity
import com.example.downloadmanager.data.settings.SettingsStore
import com.example.downloadmanager.domain.model.DownloadStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 下载通知管理器（@Singleton）：观察 Room 任务流，按状态维护通知栏。
 *
 * - 进行中：节流更新前台/进度通知（progressId）；
 * - 暂停/完成/失败：投递终态通知（eventId）并取消进度通知；
 * - 取消/删除：移除对应通知。
 * 通知内容一律来自 Room 真实状态，进度更新节流，不阻塞真实持久化。
 */
@Singleton
class DownloadNotificationManager @Inject constructor(
    private val dao: DownloadDao,
    private val notifier: DownloadNotifier,
    private val settingsStore: SettingsStore
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lastStatus = ConcurrentHashMap<Long, DownloadStatus>()
    private val lastProgressUpdate = ConcurrentHashMap<Long, Long>()
    private val lastProgressValue = ConcurrentHashMap<Long, Int>()

    fun start() {
        notifier.ensureChannels()
        scope.launch {
            dao.observeAll().collect { tasks -> update(tasks) }
        }
    }

    private fun update(tasks: List<DownloadEntity>) {
        val now = System.currentTimeMillis()
        val activeIds = HashSet<Long>()

        for (task in tasks) {
            activeIds.add(task.id)
            when (task.status) {
                DownloadStatus.DOWNLOADING -> updateProgress(task, now)
                DownloadStatus.PAUSED -> postIfChanged(task, DownloadStatus.PAUSED) {
                    notifier.notifyEvent(task.id, notifier.pausedNotification(task)); notifier.cancelProgress(task.id)
                }
                DownloadStatus.COMPLETED -> {
                    if (settingsStore.settings().notifyOnComplete) {
                        postIfChanged(task, DownloadStatus.COMPLETED) {
                            notifier.notifyEvent(task.id, notifier.completedNotification(task)); notifier.cancelProgress(task.id)
                        }
                    } else {
                        notifier.cancelProgress(task.id)
                    }
                }
                DownloadStatus.FAILED -> {
                    if (settingsStore.settings().notifyOnFailure) {
                        postIfChanged(task, DownloadStatus.FAILED) {
                            notifier.notifyEvent(task.id, notifier.failedNotification(task)); notifier.cancelProgress(task.id)
                        }
                    } else {
                        notifier.cancelProgress(task.id)
                    }
                }
                DownloadStatus.CANCELLED -> notifier.cancel(task.id)
                else -> Unit // PENDING / QUEUED 不展示通知
            }
        }

        // 任务已从数据库移除：清理对应通知
        val removed = lastStatus.keys - activeIds
        for (id in removed) {
            notifier.cancel(id)
            lastStatus.remove(id)
            lastProgressUpdate.remove(id)
            lastProgressValue.remove(id)
        }
    }

    private fun updateProgress(task: DownloadEntity, now: Long) {
        val last = lastProgressUpdate[task.id] ?: 0L
        val lastPercent = lastProgressValue[task.id] ?: -1
        val progress = task.progress.coerceIn(0, 100)
        val shouldUpdate = now - last >= PROGRESS_UPDATE_INTERVAL_MS || kotlin.math.abs(progress - lastPercent) >= PROGRESS_UPDATE_STEP
        if (!shouldUpdate) return
        lastProgressUpdate[task.id] = now
        lastProgressValue[task.id] = progress
        notifier.notifyProgress(task.id, notifier.progressNotification(task))
        lastStatus[task.id] = DownloadStatus.DOWNLOADING
    }

    /** 状态未变化时不重复投递（终态通知只投递一次） */
    private inline fun postIfChanged(task: DownloadEntity, status: DownloadStatus, block: () -> Unit) {
        if (lastStatus[task.id] == status) return
        lastStatus[task.id] = status
        block()
    }

    companion object {
        private const val PROGRESS_UPDATE_INTERVAL_MS = 800L
        private const val PROGRESS_UPDATE_STEP = 2
    }
}
