package com.example.downloadmanager.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.downloadmanager.domain.repository.DownloadRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 通知栏操作接收器：接收 PendingIntent 广播，调用 Repository 执行 暂停/继续/取消/重试。
 *
 * - 不直接修改 Room，全部经由 Repository；
 * - 使用 goAsync + 协程执行 suspend 操作；
 * - 操作幂等（Repository 内部按状态条件更新，重复点击不会造成状态错乱）。
 */
@AndroidEntryPoint
class DownloadActionReceiver : BroadcastReceiver() {

    @Inject
    lateinit var repository: DownloadRepository

    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L)
        val action = intent.action ?: return
        if (taskId <= 0L) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (action) {
                    ACTION_PAUSE -> repository.pause(taskId)
                    ACTION_RESUME -> repository.resume(taskId)
                    ACTION_CANCEL -> repository.cancel(taskId)
                    ACTION_RETRY -> repository.retry(taskId)
                }
            } catch (_: Throwable) {
                // 通知操作失败静默忽略；真实状态以 Room 为准，UI/通知会随状态流刷新
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_PAUSE = "com.example.downloadmanager.action.PAUSE"
        const val ACTION_RESUME = "com.example.downloadmanager.action.RESUME"
        const val ACTION_CANCEL = "com.example.downloadmanager.action.CANCEL"
        const val ACTION_RETRY = "com.example.downloadmanager.action.RETRY"
        const val EXTRA_TASK_ID = "extra_task_id"

        fun intent(context: Context, action: String, taskId: Long): Intent =
            Intent(context, DownloadActionReceiver::class.java)
                .setAction(action)
                .putExtra(EXTRA_TASK_ID, taskId)
    }
}
