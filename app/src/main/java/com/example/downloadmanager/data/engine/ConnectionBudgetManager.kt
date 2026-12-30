package com.example.downloadmanager.data.engine

import kotlinx.coroutines.sync.Semaphore
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 全局连接预算（进程内安全阀）。
 *
 * 使用 kotlinx 的 [Semaphore]，`acquire` 可被协程取消打断（暂停/取消时不会卡死）。
 * 硬上限为 [DownloadEngineSettings.GLOBAL_CONNECTION_HARD_CAP]；
 * 实际活跃连接数还受"单任务连接上限 × 任务并发数"约束，由各任务引擎自行保证。
 */
@Singleton
class ConnectionBudgetManager @Inject constructor() {

    private val semaphore = Semaphore(DownloadEngineSettings.GLOBAL_CONNECTION_HARD_CAP)

    suspend fun acquire() {
        semaphore.acquire()
    }

    fun release() {
        semaphore.release()
    }

    fun availablePermits(): Int = semaphore.availablePermits
}
