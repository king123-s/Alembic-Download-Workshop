package com.example.downloadmanager.data.engine

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 全局限速器单元测试，覆盖修复 5：速率未变不重置桶、极低限速不卡死。
 * 使用真实时间（BandwidthLimiter 依赖 System.nanoTime），配合 timeout 防止挂起。
 */
class BandwidthLimiterTest {

    @Test
    fun `限速为 0 时 acquire 立即返回`() = runBlocking {
        val limiter = BandwidthLimiter()
        limiter.setRate(0L)
        val t0 = System.nanoTime()
        limiter.acquire(10L * 1024 * 1024)
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue("不限速应立即返回，实际 ${ms}ms", ms < 500)
    }

    @Test
    fun `负速率按零处理`() {
        val limiter = BandwidthLimiter()
        limiter.setRate(-1L)
        assertEquals(0L, limiter.currentRate())
    }

    @Test
    fun `currentRate 返回当前速率`() {
        val limiter = BandwidthLimiter()
        limiter.setRate(12345L)
        assertEquals(12345L, limiter.currentRate())
    }

    @Test(timeout = 5_000)
    fun `极低限速下 acquire 仍能完成不卡死`() = runBlocking {
        val limiter = BandwidthLimiter()
        limiter.setRate(2_000L) // 2 KB/s
        val t0 = System.nanoTime()
        limiter.acquire(1024) // 约 512ms
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue("2KB/s 下 1KB 应约 512ms 完成，实际 ${ms}ms", ms in 200..3_000)
    }

    @Test(timeout = 10_000)
    fun `相同速率 setRate 不丢弃已积累的令牌`() = runBlocking {
        val limiter = BandwidthLimiter()
        val rate = 64_000L // 64 KB/s，桶容量 = 1 秒额度
        limiter.setRate(rate)
        delay(1_100) // 积累满桶
        limiter.setRate(rate) // 相同速率：修复后不应重置时钟
        val t0 = System.nanoTime()
        limiter.acquire(64_000)
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue("已积累满桶时应立即消费，实际 ${ms}ms", ms < 500)
    }
}
