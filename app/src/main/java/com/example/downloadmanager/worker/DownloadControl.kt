package com.example.downloadmanager.worker

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 进程内的下载控制通道（@Singleton）。
 *
 * 业务状态保存在 Room 中；这里只保存"必须立刻通知正在运行的 Worker/引擎"的易失信号：
 * 1. 暂停请求：Worker/引擎在写文件的循环里每个缓冲区检查一次，看到后先 flush/关闭流、
 *    把真实字节数写入数据库、状态置 PAUSED，然后正常结束（Result.success）。
 * 2. 暂停确认：Repository 在 pause() 里等待落盘完成（带超时兜底）。
 * 3. 活跃的 OkHttp Call：一个任务可同时持有多个连接（多连接引擎），取消/兜底暂停时全部中断。
 */
@Singleton
class DownloadControl @Inject constructor() {

    private val pauseRequests = ConcurrentHashMap.newKeySet<Long>()
    private val pauseAcks = ConcurrentHashMap<Long, CompletableDeferred<Unit>>()
    private val activeCalls = ConcurrentHashMap<Long, MutableSet<Call>>()

    // ---------- 暂停 ----------

    fun requestPause(taskId: Long) {
        pauseRequests.add(taskId)
    }

    fun isPauseRequested(taskId: Long): Boolean = pauseRequests.contains(taskId)

    fun clearPause(taskId: Long) {
        pauseRequests.remove(taskId)
    }

    fun notifyPaused(taskId: Long) {
        pauseAcks[taskId]?.complete(Unit)
    }

    suspend fun awaitPauseAck(taskId: Long, timeoutMs: Long): Boolean {
        val ack = pauseAcks.computeIfAbsent(taskId) { CompletableDeferred() }
        return try {
            if (!pauseRequests.contains(taskId)) return true
            withTimeoutOrNull(timeoutMs) { ack.await() } != null
        } finally {
            pauseAcks.remove(taskId, ack)
        }
    }

    // ---------- 活跃 Call（支持一任务多连接） ----------

    fun registerCall(taskId: Long, call: Call) {
        activeCalls.computeIfAbsent(taskId) { ConcurrentHashMap.newKeySet() }.add(call)
    }

    fun unregisterCall(taskId: Long, call: Call) {
        activeCalls[taskId]?.remove(call)
    }

    /** 中断该任务所有正在阻塞读取的网络请求（取消 / 暂停兜底时使用） */
    fun cancelAll(taskId: Long) {
        activeCalls.remove(taskId)?.forEach { runCatching { it.cancel() } }
    }
}
