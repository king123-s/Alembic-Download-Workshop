package com.example.downloadmanager.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinkCaptureTest {

    @Test
    fun extractsPlainHttpAndHttpsUrls() {
        assertEquals("http://example.com/a.zip", extractDownloadUrl("http://example.com/a.zip"))
        assertEquals("https://example.com/a.zip", extractDownloadUrl("https://example.com/a.zip"))
    }

    @Test
    fun extractsUrlEmbeddedInText() {
        assertEquals(
            "https://example.com/file.bin",
            extractDownloadUrl("下载链接：https://example.com/file.bin 请查收")
        )
    }

    @Test
    fun stripsTrailingPunctuation() {
        assertEquals("https://example.com/a.zip", extractDownloadUrl("https://example.com/a.zip。"))
        assertEquals("https://example.com/a", extractDownloadUrl("(https://example.com/a)"))
        assertEquals("https://example.com/a", extractDownloadUrl("https://example.com/a,"))
    }

    @Test
    fun ignoresTrailingClosingParenthesisWhenNotUrl() {
        // 常见浏览器分享会把 URL 包在括号里
        assertEquals("https://example.com/b.zip", extractDownloadUrl("(https://example.com/b.zip)"))
    }

    @Test
    fun returnsNullWhenNoUrl() {
        assertNull(extractDownloadUrl(null))
        assertNull(extractDownloadUrl(""))
        assertNull(extractDownloadUrl("只是一个普通文本，没有链接"))
    }

    @Test
    fun ignoresNonHttpSchemes() {
        assertNull(extractDownloadUrl("ftp://example.com/file"))
        assertNull(extractDownloadUrl("www.example.com/file"))
    }

    @Test
    fun prefersFirstUrl() {
        assertEquals(
            "https://a.com/1",
            extractDownloadUrl("https://a.com/1 and https://b.com/2")
        )
    }
}
