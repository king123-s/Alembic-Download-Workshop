package com.example.downloadmanager.data.engine

import com.example.downloadmanager.domain.model.SchedulerMode

/**
 * 多连接下载引擎的运行配置快照。
 *
 * 与 aria2 概念的对应：
 * - [maxConnectionsPerTask] ~ `--split` / `-s`
 * - [maxGlobalConnections]  ~ `--max-connection-per-server` 的进程内安全阀
 * - [minSplitSizeBytes]     ~ `--min-split-size` / `-k`
 * - [maxRetriesPerChunk]    ~ `--max-tries` / `--retry-wait`
 */
data class DownloadEngineSettings(
    val maxConnectionsPerTask: Int = 8,
    val maxGlobalConnections: Int = 16,
    val adaptiveConcurrencyEnabled: Boolean = true,
    val minSplitSizeBytes: Long = 8L * 1024 * 1024,
    val maxRetriesPerChunk: Int = 5,
    val schedulerMode: SchedulerMode = SchedulerMode.HYBRID_SPEED,
    val maxDownloadSpeedBytesPerSecond: Long = 0L,
    /** true = 用户强制单连接下载，跳过自动多连接分段 */
    val forceSingleConnection: Boolean = false
) {
    companion object {
        const val MIN_CHUNK_SIZE = 4L * 1024 * 1024        // 4 MiB
        const val MAX_CHUNK_SIZE = 32L * 1024 * 1024       // 32 MiB

        /** 全局连接硬上限（进程内安全阀，不向普通用户暴露） */
        const val GLOBAL_CONNECTION_HARD_CAP = 32

        /** 每个活动连接平均期望对应的 Chunk 数量，用于动态 Chunk 大小 */
        const val CHUNKS_PER_CONNECTION = 8
    }
}
