package com.example.downloadmanager.data.network

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 资源探测的 MockWebServer 测试：验证 206 / 200 / 失败 / Digest 摘要解析。
 */
class ResourceProbeTest {

    private lateinit var server: MockWebServer
    private lateinit var probe: ResourceProbe

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        probe = ResourceProbe(DownloadHttpClient())
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun url(): String = server.url("/file.bin").toString()

    @Test
    fun `206 返回支持 Range 与总长度且不标记失败`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-0/100")
                .setHeader("ETag", "\"abc\"")
                .setBody("x")
        )
        val info = probe.probe(url())
        assertTrue(info.supportsRange)
        assertEquals(100L, info.totalBytes)
        assertEquals("\"abc\"", info.strongEtag)
        assertFalse(info.failed)
    }

    @Test
    fun `200 返回不支持 Range 且不标记失败`() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("hello"))
        val info = probe.probe(url())
        assertFalse(info.supportsRange)
        assertEquals(5L, info.totalBytes)
        assertFalse(info.failed)
    }

    @Test
    fun `非 200 或 206 响应标记探测失败`() {
        server.enqueue(MockResponse().setResponseCode(500))
        val info = probe.probe(url())
        assertTrue(info.failed)
        assertFalse(info.supportsRange)
    }

    @Test
    fun `206 但 Content-Range 非法标记探测失败`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-0/*")
                .setBody("x")
        )
        val info = probe.probe(url())
        assertTrue(info.failed)
        assertFalse(info.supportsRange)
    }

    @Test
    fun `解析 Digest 头中的 SHA-256 供下载完成比对`() {
        val sha = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Length", "3")
                .setHeader("Digest", "sha-256=$sha")
                .setBody("abc")
        )
        val info = probe.probe(url())
        assertEquals(sha, info.checksumSha256)
    }

    @Test
    fun `无摘要头时 checksumSha256 为 null`() {
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Length", "3").setBody("abc"))
        assertNull(probe.probe(url()).checksumSha256)
    }
}
