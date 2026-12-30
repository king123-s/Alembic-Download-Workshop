package com.example.downloadmanager.notification

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.webkit.MimeTypeMap
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import androidx.work.ForegroundInfo
import com.example.downloadmanager.R
import com.example.downloadmanager.data.database.DownloadEntity
import com.example.downloadmanager.ui.detail.DownloadDetailActivity
import com.example.downloadmanager.util.FileNameUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 下载通知构建器（@Singleton）：通知渠道、各状态通知、稳定的通知 ID、操作 PendingIntent。
 *
 * ID 约定：
 * - 进行中/前台通知：`progressId(taskId)`（WorkManager setForeground 使用同一 ID，进度更新直接 notify 覆盖）；
 * - 暂停/完成/失败等终态通知：`eventId(taskId)`（独立于前台通知，避免 FGS 结束把终态通知一起移除）。
 */
@Singleton
class DownloadNotifier @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private val manager get() = NotificationManagerCompat.from(context)

    fun ensureChannels() {
        createChannel(CHANNEL_PROGRESS, "下载进行中", NotificationManagerCompat.IMPORTANCE_LOW)
        createChannel(CHANNEL_COMPLETED, "下载完成", NotificationManagerCompat.IMPORTANCE_DEFAULT)
        createChannel(CHANNEL_FAILED, "下载异常", NotificationManagerCompat.IMPORTANCE_DEFAULT)
    }

    /** 前台通知（WorkManager setForeground 使用） */
    fun foregroundInfo(task: DownloadEntity): ForegroundInfo {
        val notification = progressNotification(task)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        return ForegroundInfo(progressId(task.id), notification, type)
    }

    fun progressNotification(task: DownloadEntity): Notification {
        val builder = baseBuilder(task, CHANNEL_PROGRESS)
        builder.setContentTitle(task.fileName)
        builder.setContentText(progressText(task))
        builder.setProgress(100, task.progress.coerceIn(0, 100), false)
        builder.setOnlyAlertOnce(true)
        builder.addAction(0, context.getString(R.string.action_pause), actionP(DownloadActionReceiver.ACTION_PAUSE, task.id))
        builder.addAction(0, context.getString(R.string.action_cancel), actionP(DownloadActionReceiver.ACTION_CANCEL, task.id))
        builder.setOngoing(true)
        return builder.build()
    }

    fun pausedNotification(task: DownloadEntity): Notification {
        val builder = baseBuilder(task, CHANNEL_PROGRESS)
        builder.setContentTitle(task.fileName)
        builder.setContentText("${context.getString(R.string.status_paused)} · ${FileNameUtils.formatSizeProgress(task.downloadedBytes, task.totalBytes)}")
        builder.setProgress(0, 0, false)
        builder.setOngoing(false)
        builder.setAutoCancel(true)
        builder.addAction(0, context.getString(R.string.action_resume), actionP(DownloadActionReceiver.ACTION_RESUME, task.id))
        builder.addAction(0, context.getString(R.string.action_cancel), actionP(DownloadActionReceiver.ACTION_CANCEL, task.id))
        return builder.build()
    }

    fun completedNotification(task: DownloadEntity): Notification {
        val size = if (task.totalBytes > 0L) task.totalBytes else task.downloadedBytes
        val builder = baseBuilder(task, CHANNEL_COMPLETED)
        builder.setContentTitle(task.fileName)
        builder.setContentText("${context.getString(R.string.status_completed)} · ${FileNameUtils.formatBytes(size)}")
        builder.setProgress(0, 0, false)
        builder.setOngoing(false)
        builder.setAutoCancel(true)
        builder.addAction(0, context.getString(R.string.action_open), openPendingIntent(File(task.filePath), task.fileName))
        return builder.build()
    }

    fun failedNotification(task: DownloadEntity): Notification {
        val reason = task.errorMessage?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.download_failed_generic)
        val builder = baseBuilder(task, CHANNEL_FAILED)
        builder.setContentTitle(task.fileName)
        builder.setContentText(reason)
        builder.setProgress(0, 0, false)
        builder.setOngoing(false)
        builder.setAutoCancel(true)
        builder.addAction(0, context.getString(R.string.action_retry), actionP(DownloadActionReceiver.ACTION_RETRY, task.id))
        return builder.build()
    }

    fun notifyProgress(taskId: Long, notification: Notification) {
        runCatching { manager.notify(progressId(taskId), notification) }
    }

    fun notifyEvent(taskId: Long, notification: Notification) {
        runCatching { manager.notify(eventId(taskId), notification) }
    }

    fun cancel(taskId: Long) {
        runCatching { manager.cancel(progressId(taskId)) }
        runCatching { manager.cancel(eventId(taskId)) }
    }

    fun cancelProgress(taskId: Long) {
        runCatching { manager.cancel(progressId(taskId)) }
    }

    fun progressId(taskId: Long): Int = (taskId % 1_000_000).toInt()
    fun eventId(taskId: Long): Int = progressId(taskId) + 1_000_000

    // ---------------------------------------------------------------------------------------------

    private fun baseBuilder(task: DownloadEntity, channel: String): NotificationCompat.Builder =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_download)
            .setContentIntent(contentIntent(task.id))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

    private fun progressText(task: DownloadEntity): String {
        val size = FileNameUtils.formatSizeProgress(task.downloadedBytes, task.totalBytes)
        return if (task.totalBytes > 0L) {
            "${task.progress.coerceIn(0, 100)}% · $size"
        } else {
            size
        }
    }

    private fun contentIntent(taskId: Long): PendingIntent =
        PendingIntent.getActivity(
            context,
            taskId.toInt(),
            DownloadDetailActivity.intent(context, taskId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun actionP(action: String, taskId: Long): PendingIntent {
        val intent = DownloadActionReceiver.intent(context, action, taskId)
        val requestCode = (taskId.toInt() * 16) + actionCode(action)
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun actionCode(action: String): Int = when (action) {
        DownloadActionReceiver.ACTION_PAUSE -> 0
        DownloadActionReceiver.ACTION_RESUME -> 1
        DownloadActionReceiver.ACTION_CANCEL -> 2
        DownloadActionReceiver.ACTION_RETRY -> 3
        else -> 4
    }

    private fun openPendingIntent(file: File, fileName: String): PendingIntent {
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val mime = mimeType(fileName)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return PendingIntent.getActivity(
            context,
            file.absolutePath.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun mimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "")
        return if (ext.isNotEmpty()) {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.lowercase()) ?: "application/octet-stream"
        } else {
            "application/octet-stream"
        }
    }

    private fun createChannel(id: String, name: String, importance: Int) {
        val channel = NotificationChannelCompat.Builder(id, importance)
            .setName(name)
            .build()
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_PROGRESS = "download_progress"
        const val CHANNEL_COMPLETED = "download_completed"
        const val CHANNEL_FAILED = "download_failed"
    }
}
