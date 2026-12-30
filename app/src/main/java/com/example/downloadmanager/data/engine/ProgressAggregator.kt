package com.example.downloadmanager.data.engine

import java.util.concurrent.atomic.AtomicLong

/**
 * 进度聚合器：合并实时接收字节数、基于 EWMA 的平滑速度。
 *
 * [baseBytes] 是本次运行开始时已持久化的可信字节数（来自各 Chunk 的 downloadedBytes 之和），
 * 用于恢复场景下正确计算总进度；[totalBytes] 未知时为 -1。
 */
class ProgressAggregator(
    private val totalBytes: Long,
    baseBytes: Long
) {
    private val received = AtomicLong(0L)
    private val base = baseBytes

    @Volatile
    private var lastSpeed = 0L
    private var lastSampleTime = 0L
    private var lastSampleBytes = baseBytes

    fun add(bytes: Long) {
        received.addAndGet(bytes)
    }

    fun downloadedBytes(): Long = base + received.get()

    fun progress(): Int =
        if (totalBytes > 0L) ((downloadedBytes() * 100) / totalBytes).toInt().coerceIn(0, 100) else 0

    /**
     * 采样平滑速度（字节/秒）。滑动窗口小于 250ms 时直接沿用上次速度，避免抖动。
     */
    fun sampleSpeed(nowMs: Long): Long {
        val bytes = downloadedBytes()
        if (lastSampleTime == 0L) {
            lastSampleTime = nowMs
            lastSampleBytes = bytes
            return 0L
        }
        val elapsed = nowMs - lastSampleTime
        if (elapsed < SAMPLE_INTERVAL_MS) return lastSpeed
        val delta = bytes - lastSampleBytes
        val instant = if (elapsed > 0L && delta >= 0L) delta * 1000L / elapsed else 0L
        val smoothed = if (lastSpeed > 0L && instant > 0L) (lastSpeed + instant) / 2L else instant
        lastSpeed = smoothed
        lastSampleTime = nowMs
        lastSampleBytes = bytes
        return smoothed
    }

    fun remainingMillis(speedBps: Long): Long? {
        if (totalBytes <= 0L) return null
        val remaining = (totalBytes - downloadedBytes()).coerceAtLeast(0L)
        if (speedBps <= 0L || remaining <= 0L) return null
        return remaining * 1000L / speedBps
    }

    companion object {
        private const val SAMPLE_INTERVAL_MS = 250L
    }
}
