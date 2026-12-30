package com.example.downloadmanager.data.network

import com.example.downloadmanager.data.engine.Sha256
import okhttp3.Response
import javax.inject.Inject

/** 资源探测结果（用于多连接准入判定与一致性校验） */
data class ProbeInfo(
    /** 服务器是否支持 Range（返回了合法的 206） */
    val supportsRange: Boolean,
    /** 文件总长度，-1 表示未知 */
    val totalBytes: Long,
    /** 强 ETag（已剔除 `W/` 弱 ETag）；null 表示无可靠强验证器 */
    val strongEtag: String?,
    /** Last-Modified HTTP-date */
    val lastModified: String?,
    /** 重定向后的最终 URL */
    val finalUrl: String,
    /** Content-Type */
    val contentType: String?,
    /** 服务器提供的 SHA-256 十六进制摘要（若无则为 null） */
    val checksumSha256: String? = null,
    /** 本次探测是否失败（网络异常 / 非 200/206 / 206 但 Content-Range 非法） */
    val failed: Boolean = false
)

/**
 * 资源探测：使用 `GET` + `Range: bytes=0-0` 实际探测 Range 能力，
 * 而非仅依赖 HEAD（部分服务器对 HEAD 与 GET 的 Range 支持不一致）。
 *
 * 只有返回合法的 206 且 `Content-Range` 总长度为已知正数时，才认为支持多连接分段。
 */
class ResourceProbe @Inject constructor(
    private val httpClient: DownloadHttpClient
) {

    fun probe(url: String): ProbeInfo {
        val client = httpClient.client
        return try {
            client.newCall(httpClient.buildProbeRequest(url)).execute().use { resp ->
                when (resp.code) {
                    206 -> fromPartial(resp)
                    200 -> ProbeInfo(
                        supportsRange = false,
                        totalBytes = resp.body?.contentLength()?.coerceAtLeast(-1L) ?: -1L,
                        strongEtag = null,
                        lastModified = resp.header("Last-Modified"),
                        finalUrl = resp.request.url.toString(),
                        contentType = resp.header("Content-Type"),
                        checksumSha256 = Sha256.parseSha256Hex(resp.header("X-Checksum-Sha256"), resp.header("Digest"))
                    )
                    else -> ProbeInfo(
                        supportsRange = false,
                        totalBytes = -1L,
                        strongEtag = null,
                        lastModified = null,
                        finalUrl = resp.request.url.toString(),
                        contentType = null,
                        failed = true
                    )
                }
            }
        } catch (_: Exception) {
            ProbeInfo(false, -1L, null, null, url, null, failed = true)
        }
    }

    private fun fromPartial(resp: Response): ProbeInfo {
        val range = ContentRangeParser.parse(resp.header("Content-Range"))
        val total = range?.total ?: -1L
        val valid = range != null && range.start == 0L && total > 0L
        if (!valid) {
            return ProbeInfo(false, -1L, null, null, resp.request.url.toString(), null, failed = true)
        }
        return ProbeInfo(
            supportsRange = true,
            totalBytes = total,
            strongEtag = strongEtag(resp.header("ETag")),
            lastModified = resp.header("Last-Modified"),
            finalUrl = resp.request.url.toString(),
            contentType = resp.header("Content-Type"),
            checksumSha256 = Sha256.parseSha256Hex(resp.header("X-Checksum-Sha256"), resp.header("Digest"))
        )
    }

    /** 只接受强 ETag；`W/` 开头的弱 ETag 一律视为不可用 */
    private fun strongEtag(etag: String?): String? {
        val raw = etag?.trim() ?: return null
        if (raw.isBlank() || raw.startsWith("W/", ignoreCase = true)) return null
        return raw
    }
}
