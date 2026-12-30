package com.example.downloadmanager.data.engine

import com.example.downloadmanager.data.disk.DiskSpaceException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Locale
import javax.net.ssl.SSLException

/** Chunk 级错误分类结果 */
data class ChunkErrorClassification(
    /** 错误分类码（用于落库 lastErrorCode 与展示） */
    val code: String,
    /** 是否值得有限重试 */
    val retryable: Boolean,
    /** 退避等待时长（毫秒） */
    val backoffMs: Long,
    /** 是否需要降低该 Host 的并发（429 / 503 等限流信号） */
    val hostCooldown: Boolean
)

/**
 * 把 Chunk 下载中的异常/HTTP 状态分类为"可有限重试 / 不可恢复 / 需 Host 冷却"。
 *
 * 注意：Range 请求返回 200（服务器忽略 Range）是资源一致性/服务器行为异常信号，
 * 不允许与其他 206 结果合并，应升级为任务级降级，而不是 Chunk 无限重试。
 */
object ChunkErrorPolicy {

    fun classify(t: Throwable): ChunkErrorClassification = when (t) {
        is DiskSpaceException -> ChunkErrorClassification("DISK_FULL", false, 0L, false)
        is SocketTimeoutException -> ChunkErrorClassification("TIMEOUT", true, 2000L, false)
        is UnknownHostException -> ChunkErrorClassification("DNS", true, 3000L, false)
        is ConnectException -> ChunkErrorClassification("CONNECT", true, 2000L, false)
        is SSLException -> ChunkErrorClassification("SSL", true, 2000L, false)
        is IOException -> ChunkErrorClassification("IO", true, 1500L, false)
        else -> ChunkErrorClassification("UNKNOWN", false, 0L, false)
    }

    fun classify(code: Int, retryAfter: String?): ChunkErrorClassification = when (code) {
        408 -> ChunkErrorClassification("TIMEOUT", true, 2000L, false)
        429 -> ChunkErrorClassification("RATE_LIMIT", true, backoffFrom(retryAfter, 5000L), true)
        503 -> ChunkErrorClassification("UNAVAILABLE", true, backoffFrom(retryAfter, 5000L), true)
        500, 502, 504 -> ChunkErrorClassification("SERVER_5XX", true, 2000L, false)
        404 -> ChunkErrorClassification("NOT_FOUND", false, 0L, false)
        401, 403 -> ChunkErrorClassification("AUTH", false, 0L, false)
        416 -> ChunkErrorClassification("RANGE_NOT_SATISFIABLE", false, 0L, false)
        else -> ChunkErrorClassification("HTTP_$code", false, 0L, false)
    }

    /** 解析 Retry-After：优先 delta-seconds，其次 HTTP-date，均钳制到 [1s, 60s] */
    private fun backoffFrom(retryAfter: String?, default: Long): Long {
        val raw = retryAfter?.trim() ?: return default
        // delta-seconds 形式："120"
        raw.toLongOrNull()?.let { return it.coerceIn(1L, 60L) * 1000L }
        // HTTP-date 形式："Wed, 21 Oct 2015 07:28:00 GMT"
        return try {
            val date = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).parse(raw)
            if (date == null) default
            else (date.time - System.currentTimeMillis()).coerceIn(1000L, 60_000L)
        } catch (_: Exception) {
            default
        }
    }
}
