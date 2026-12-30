package com.example.downloadmanager.data.engine

import com.example.downloadmanager.data.disk.DiskSpaceException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Chunk 级错误分类单元测试（P1-02）：403 永久失败、429 有限退避与 Retry-After 解析。
 */
class ChunkErrorPolicyTest {

    // ---------------------------------------------------------------------------------------------
    // HTTP 状态码分类
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `403 返回永久失败不重试`() {
        val c = ChunkErrorPolicy.classify(403, null)
        assertEquals("AUTH", c.code)
        assertFalse(c.retryable)
        assertFalse(c.hostCooldown)
    }

    @Test
    fun `429 返回有限重试并触发主机冷却`() {
        val c = ChunkErrorPolicy.classify(429, null)
        assertEquals("RATE_LIMIT", c.code)
        assertTrue(c.retryable)
        assertTrue(c.hostCooldown)
        assertEquals(5000L, c.backoffMs)
    }

    @Test
    fun `429 解析 Retry-After 秒数`() {
        val c = ChunkErrorPolicy.classify(429, "3")
        assertEquals(3000L, c.backoffMs)
    }

    @Test
    fun `429 Retry-After 秒数钳制到 60 秒`() {
        val c = ChunkErrorPolicy.classify(429, "120")
        assertEquals(60_000L, c.backoffMs)
    }

    @Test
    fun `429 无法解析 Retry-After 时回退默认值`() {
        assertEquals(5000L, ChunkErrorPolicy.classify(429, "not-a-date").backoffMs)
    }

    @Test
    fun `503 触发主机冷却`() {
        val c = ChunkErrorPolicy.classify(503, "10")
        assertEquals("UNAVAILABLE", c.code)
        assertTrue(c.retryable)
        assertTrue(c.hostCooldown)
        assertEquals(10_000L, c.backoffMs)
    }

    @Test
    fun `500 类错误有限重试但不降并发`() {
        val c = ChunkErrorPolicy.classify(502, null)
        assertEquals("SERVER_5XX", c.code)
        assertTrue(c.retryable)
        assertFalse(c.hostCooldown)
    }

    @Test
    fun `404 与 416 永久失败`() {
        assertFalse(ChunkErrorPolicy.classify(404, null).retryable)
        assertFalse(ChunkErrorPolicy.classify(416, null).retryable)
    }

    // ---------------------------------------------------------------------------------------------
    // Throwable 分类
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `磁盘满不重试`() {
        val c = ChunkErrorPolicy.classify(DiskSpaceException(0L))
        assertEquals("DISK_FULL", c.code)
        assertFalse(c.retryable)
    }

    @Test
    fun `网络异常按类型区分并有限重试`() {
        assertTrue(ChunkErrorPolicy.classify(SocketTimeoutException()).retryable)
        assertTrue(ChunkErrorPolicy.classify(UnknownHostException()).retryable)
        assertTrue(ChunkErrorPolicy.classify(ConnectException()).retryable)
        assertTrue(ChunkErrorPolicy.classify(IOException("reset")).retryable)
    }

    @Test
    fun `未知异常不重试`() {
        assertFalse(ChunkErrorPolicy.classify(RuntimeException("boom")).retryable)
    }
}
