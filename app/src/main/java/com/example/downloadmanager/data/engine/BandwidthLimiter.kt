package com.example.downloadmanager.data.engine

import kotlinx.coroutines.delay
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 全局下载带宽限制器（Token Bucket，@Singleton）。
 *
 * - 所有任务、所有 Chunk、所有 HTTP 连接共享同一个令牌桶，避免每个连接独立拿到完整额度；
 * - 使用 [System.nanoTime] 单调时钟；
 * - 桶容量 = 1 秒额度，避免长时间闲置后突发流量；
 * - 等待令牌时用协程 `delay` 挂起（可被取消/暂停打断），不阻塞线程；
 * - `rate = 0` 表示不限速。
 */
@Singleton
class BandwidthLimiter @Inject constructor() {

    @Volatile
    private var rateBytesPerSecond = 0L
    private var tokens = 0.0
    private var lastRefillNanos = System.nanoTime()

    /** 动态修改限速（0 = 不限速），运行中的任务下一轮 acquire 即生效 */
    fun setRate(bytesPerSecond: Long) {
        val rate = bytesPerSecond.coerceAtLeast(0L)
        synchronized(this) {
            // 速率未变不重置桶/时钟，避免周期性调用（引擎控制器每 500ms 调用一次）丢失已积累的令牌
            if (rate == rateBytesPerSecond) return
            rateBytesPerSecond = rate
            if (rate <= 0L) {
                tokens = 0.0
            } else {
                // 修改限速后收紧桶容量，避免按旧速率积累的突发
                tokens = minOf(tokens, rate.toDouble())
            }
            lastRefillNanos = System.nanoTime()
        }
    }

    fun currentRate(): Long = rateBytesPerSecond

    /** 消费 [bytes] 个令牌；额度不足时协程挂起等待补足 */
    suspend fun acquire(bytes: Long) {
        while (true) {
            val waitNanos = reserve(bytes)
            if (waitNanos <= 0L) return
            val waitMs = waitNanos / 1_000_000L
            delay(if (waitMs <= 0L) 1L else waitMs)
        }
    }

    /** 返回需要等待的纳秒数；<=0 表示已成功消费 */
    private fun reserve(bytes: Long): Long {
        val rate = rateBytesPerSecond
        if (rate <= 0L || bytes <= 0L) return 0L
        synchronized(this) {
            val now = System.nanoTime()
            val elapsedNanos = (now - lastRefillNanos).coerceAtLeast(0L)
            val refill = elapsedNanos.toDouble() / 1_000_000_000.0 * rate
            tokens = minOf(rate.toDouble(), tokens + refill)
            lastRefillNanos = now
            if (tokens >= bytes) {
                tokens -= bytes
                return 0L
            }
            val deficit = bytes - tokens
            return (deficit / rate * 1_000_000_000.0).toLong().coerceAtLeast(1L)
        }
    }
}
