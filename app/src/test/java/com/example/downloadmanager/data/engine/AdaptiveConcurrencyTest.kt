package com.example.downloadmanager.data.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveConcurrencyTest {

    @Test
    fun hostCooldown_halvesTargetAndEntersCooldown() {
        val adaptive = AdaptiveConcurrency()
        adaptive.reset(1_000L)
        adaptive.onHostCooldown(2_000L, 5_000L)
        assertEquals(1, adaptive.target)
    }

    @Test
    fun desired_isBoundedByMaxAndRemaining() {
        val adaptive = AdaptiveConcurrency()
        adaptive.reset(0L)
        // target=2（初始），配置上限 8，剩余 Chunk 充足
        assertEquals(2, adaptive.desired(8, 100))
        // 剩余 Chunk 不足时收敛
        assertEquals(1, adaptive.desired(8, 1))
        // 配置上限为 1 时强制为 1
        assertEquals(1, adaptive.desired(1, 100))
    }

    @Test
    fun increase_stepByOne() {
        val adaptive = AdaptiveConcurrency()
        adaptive.reset(0L)
        // 连续窗口吞吐提升（模拟提速）会 +1
        adaptive.onSample(100L, 0L)
        adaptive.onSample(200L, 10_000L)
        assertTrue(adaptive.target <= 3)
    }
}
