package com.example.downloadmanager.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.downloadmanager.data.settings.SettingsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * WorkManager 调度器：只负责"把某个任务的 WorkRequest 放进/移出 WorkManager"。
 * 不保存任何业务状态，业务状态全部在 Room 中。
 *
 * - 每个任务一个唯一工作名 `download-task-<id>`，配合 ExistingWorkPolicy.KEEP 防止同一任务重复执行；
 * - 约束：需要网络连接（断网时不启动；下载中失去网络时 WorkManager 会停止 Worker 并在网络恢复后重新执行，
 *   此时业务状态保持 DOWNLOADING，Worker 重新启动后会从临时文件断点续传）；
 * - WorkManager 持久化自己的数据库，因此 App 重启 / 设备重启后未完成的工作会被系统重新调度。
 */
@Singleton
class DownloadScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsStore: SettingsStore
) {

    private val workManager: WorkManager
        get() = WorkManager.getInstance(context)

    /**
     * 入队（唯一工作名，KEEP）。阻塞直到 WorkManager 持久化完本次入队请求。
     *
     * @return 本次创建的 WorkRequest 的 id；调用方可用 [isWorkRecorded] 确认它是否真的被接受
     * （KEEP 策略下，如果同名旧工作尚未结束，本次请求会被忽略，此时该 id 不会出现在 WorkManager 中）
     */
    fun enqueue(taskId: Long): UUID {
        val networkType = if (settingsStore.settings().wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val request: OneTimeWorkRequest = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_TASK_ID to taskId))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(networkType)
                    .build()
            )
            .addTag(TAG)
            .build()
        runCatching {
            workManager.enqueueUniqueWork(uniqueName(taskId), ExistingWorkPolicy.KEEP, request).result.get()
        }
        return request.id
    }

    /** 该 WorkRequest 是否已被 WorkManager 接受并记录 */
    fun isWorkRecorded(requestId: UUID): Boolean =
        runCatching { workManager.getWorkInfoById(requestId).get() != null }.getOrDefault(false)

    /** 该任务是否存在尚未结束（ENQUEUED / RUNNING / BLOCKED）的 Work */
    fun hasUnfinishedWork(taskId: Long): Boolean = runCatching {
        workManager.getWorkInfosForUniqueWork(uniqueName(taskId)).get().any { !it.state.isFinished }
    }.getOrDefault(false)

    /** 取消并删除该任务的所有 Work（用于取消、删除、暂停兜底） */
    fun cancel(taskId: Long) {
        runCatching { workManager.cancelUniqueWork(uniqueName(taskId)) }
    }

    companion object {
        const val TAG = "download_task"

        fun uniqueName(taskId: Long): String = "download-task-$taskId"
    }
}
