package com.example.downloadmanager.data.network

import com.example.downloadmanager.util.ContentDispositionParser
import okhttp3.Request
import javax.inject.Inject

/** 远程文件探测结果 */
data class ProbeResult(
    /** 文件大小，-1 表示未知 */
    val fileSize: Long,
    val supportsRange: Boolean,
    /** 服务器通过 Content-Disposition 建议的文件名（无则 null） */
    val suggestedName: String?
)

/**
 * 轻量探测：HEAD 优先，失败回退到 `Range: bytes=0-0` 的 GET，
 * 用于「添加下载」页展示真实的文件大小、服务器分段能力与建议文件名。
 */
class HttpProber @Inject constructor(
    private val httpClient: DownloadHttpClient
) {

    fun probe(url: String): ProbeResult {
        val client = httpClient.client

        // 1) HEAD
        try {
            val req = Request.Builder().url(url).head().header("Accept-Encoding", "identity").build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val length = resp.header("Content-Length")?.toLongOrNull()?.coerceAtLeast(-1L) ?: -1L
                    val acceptRanges = resp.header("Accept-Ranges")?.isNotBlank() == true
                    val name = ContentDispositionParser.parseFilename(resp.header("Content-Disposition"))
                    return ProbeResult(length, acceptRanges, name)
                }
            }
        } catch (_: Exception) {
            // HEAD 不被支持或网络异常，继续尝试 GET
        }

        // 2) GET Range 0-0
        try {
            val req = Request.Builder().url(url)
                .header("Range", "bytes=0-0")
                .header("Accept-Encoding", "identity")
                .get().build()
            client.newCall(req).execute().use { resp ->
                val name = ContentDispositionParser.parseFilename(resp.header("Content-Disposition"))
                return when {
                    resp.code == 206 -> ProbeResult(
                        fileSize = parseContentRangeTotal(resp.header("Content-Range")),
                        supportsRange = true,
                        suggestedName = name
                    )
                    resp.isSuccessful -> ProbeResult(
                        fileSize = resp.body?.contentLength()?.coerceAtLeast(-1L) ?: -1L,
                        supportsRange = false,
                        suggestedName = name
                    )
                    else -> ProbeResult(-1L, false, null)
                }
            }
        } catch (_: Exception) {
            return ProbeResult(-1L, false, null)
        }
    }

    private fun parseContentRangeTotal(header: String?): Long {
        // "bytes 0-0/12345" → 12345
        val raw = header ?: return -1L
        val idx = raw.lastIndexOf('/')
        if (idx < 0) return -1L
        return raw.substring(idx + 1).trim().toLongOrNull() ?: -1L
    }
}