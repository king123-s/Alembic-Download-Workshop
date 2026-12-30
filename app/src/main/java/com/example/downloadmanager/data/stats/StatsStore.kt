package com.example.downloadmanager.data.stats

import android.content.Context
import android.os.SystemClock
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** 下载统计快照 */
data class StatsSnapshot(
    val cumulativeBytes: Long = 0L,
    val peakBps: Long = 0L,
    var speedAccumulator: Long = 0L,
    var timeAccumulator: Long = 0L,
    val daily: Map<String, Long> = emptyMap(),
    val totalTasks: Long = 0L,
    val completedTasks: Long = 0L,
    val failedTasks: Long = 0L,
    val typeBytes: Map<String, Long> = emptyMap()
) {
    val todayBytes: Long get() = daily[todayKey()] ?: 0L

    /** 时间加权平均速度（字节/秒） */
    val averageBps: Long get() =
        if (timeAccumulator > 0L) speedAccumulator / timeAccumulator else 0L
}

fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

/**
 * 下载统计存储：累计下载量、每日下载量、峰值速度、时间加权平均速度、任务计数与文件类型容量占比。
 * 全部数据来自真实下载事件与真实速度采样；任务计数持久化，删除任务记录后仍保留历史统计。
 */
@Singleton
class StatsStore @Inject constructor(
    @ApplicationContext context: Context
) {

    private val prefs = context.getSharedPreferences("download_stats", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<StatsSnapshot> = _state.asStateFlow()

    private var lastPersistMs = 0L

    /** 创建任务时调用：累计任务总数 */
    fun onTaskCreated() {
        synchronized(this) {
            val next = _state.value.copy(totalTasks = _state.value.totalTasks + 1)
            _state.value = next
            persistSummary(next)
        }
    }

    /** 一个下载任务真正完成时调用（由 Worker 落库成功后触发） */
    fun onTaskCompleted(bytes: Long, fileName: String?) {
        if (bytes <= 0L) return
        synchronized(this) {
            val s = _state.value
            val key = todayKey()
            val daily = s.daily.toMutableMap().apply { this[key] = (this[key] ?: 0L) + bytes }
            val type = classifyType(fileName)
            val typeBytes = s.typeBytes.toMutableMap().apply {
                this[type] = (this[type] ?: 0L) + bytes
            }
            val next = s.copy(
                cumulativeBytes = s.cumulativeBytes + bytes,
                daily = daily,
                completedTasks = s.completedTasks + 1,
                typeBytes = typeBytes
            )
            _state.value = next
            persist(next)
        }
    }

    /** 任务进入 FAILED 终态时调用：累计失败任务数 */
    fun onTaskFailed() {
        synchronized(this) {
            val next = _state.value.copy(failedTasks = _state.value.failedTasks + 1)
            _state.value = next
            persistSummary(next)
        }
    }

    /** 记录一段时间内的吞吐量样本（速度 × 时长），用于峰值与时间加权平均。仅接受真实速度。 */
    fun recordSpeed(speedBps: Long, elapsedMs: Long) {
        if (speedBps <= 0L || elapsedMs <= 0L) return
        synchronized(this) {
            val s = _state.value
            val next = s.copy(
                peakBps = maxOf(s.peakBps, speedBps),
                speedAccumulator = s.speedAccumulator + speedBps * elapsedMs,
                timeAccumulator = s.timeAccumulator + elapsedMs
            )
            _state.value = next
            val now = SystemClock.elapsedRealtime()
            if (now - lastPersistMs > 3000L) {
                lastPersistMs = now
                persistCounters(next)
            }
        }
    }

    private fun persist(s: StatsSnapshot) {
        val editor = prefs.edit().putLong("cumulative", s.cumulativeBytes)
        s.daily.forEach { (k, v) -> editor.putLong("day_$k", v) }
        editor.putLong("peak", s.peakBps)
            .putLong("acc_speed", s.speedAccumulator)
            .putLong("acc_time", s.timeAccumulator)
            .putLong("total_tasks", s.totalTasks)
            .putLong("completed_tasks", s.completedTasks)
            .putLong("failed_tasks", s.failedTasks)
        s.typeBytes.forEach { (k, v) -> editor.putLong("type_$k", v) }
        editor.apply()
    }

    private fun persistSummary(s: StatsSnapshot) {
        prefs.edit()
            .putLong("cumulative", s.cumulativeBytes)
            .putLong("total_tasks", s.totalTasks)
            .putLong("completed_tasks", s.completedTasks)
            .putLong("failed_tasks", s.failedTasks)
            .apply()
    }

    private fun persistCounters(s: StatsSnapshot) {
        prefs.edit()
            .putLong("peak", s.peakBps)
            .putLong("acc_speed", s.speedAccumulator)
            .putLong("acc_time", s.timeAccumulator)
            .apply()
    }

    private fun load(): StatsSnapshot {
        val daily = prefs.all
            .filterKeys { it.startsWith("day_") }
            .mapKeys { it.key.removePrefix("day_") }
            .mapValues { (it.value as? Long) ?: 0L }
        val typeBytes = prefs.all
            .filterKeys { it.startsWith("type_") }
            .mapKeys { it.key.removePrefix("type_") }
            .mapValues { (it.value as? Long) ?: 0L }
        return StatsSnapshot(
            cumulativeBytes = prefs.getLong("cumulative", 0L),
            peakBps = prefs.getLong("peak", 0L),
            speedAccumulator = prefs.getLong("acc_speed", 0L),
            timeAccumulator = prefs.getLong("acc_time", 0L),
            daily = daily,
            totalTasks = prefs.getLong("total_tasks", 0L),
            completedTasks = prefs.getLong("completed_tasks", 0L),
            failedTasks = prefs.getLong("failed_tasks", 0L),
            typeBytes = typeBytes
        )
    }

    companion object {
        /** 文件类型分类（按扩展名兜底；与 UI 的 TaskUi.fileTypeOf 保持一致） */
        fun classifyType(fileName: String?): String {
            val ext = fileName?.substringAfterLast('.', missingDelimiterValue = "")?.lowercase().orEmpty()
            return when (ext) {
                "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v", "mpg", "mpeg", "3gp", "ts", "rm", "rmvb" -> "VIDEO"
                "mp3", "wav", "flac", "aac", "ogg", "m4a", "wma", "opus", "mid", "midi" -> "AUDIO"
                "jpg", "jpeg", "png", "gif", "bmp", "webp", "svg", "heic", "tif", "tiff", "ico" -> "IMAGE"
                "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso", "apk", "dmg", "jar" -> "ARCHIVE"
                "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv", "epub", "mobi", "rtf", "odt" -> "DOCUMENT"
                else -> "OTHER"
            }
        }
    }
}
