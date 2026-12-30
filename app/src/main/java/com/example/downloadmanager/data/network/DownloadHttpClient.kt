package com.example.downloadmanager.data.network

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 下载用 OkHttp 客户端。
 *
 * 关键点：
 * - Accept-Encoding: identity —— 禁止 OkHttp 透明 gzip 解压，否则 Content-Length 是压缩后长度、
 *   实际读出的是解压后字节数，会导致进度计算错误 & Range 偏移错乱。
 * - callTimeout(0) —— 大文件下载总时长不可预估，只限制连接/单次读写超时。
 * - followRedirects(true) —— 支持 301/302/307 直链跳转。
 */
class DownloadHttpClient {

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        // 仅 HTTP/1.1：分段下载依赖每个逻辑连接对应独立 TCP 连接；
        // HTTP/2 多路复用会让多个分段共享同一连接，破坏"多连接"语义且可能削弱限速/并发控制。
        // 本客户端仅服务下载/探测请求，无其他依赖 HTTP/2 的业务。
        .protocols(listOf(Protocol.HTTP_1_1))
        .build()

    /**
     * 构造下载请求。
     *
     * @param rangeStart 本地临时文件已有字节数；> 0 时附加 `Range: bytes=rangeStart-`
     * @param etag       上次响应的 ETag；有值时附加 `If-Range`，文件在服务端发生变化时服务器会返回 200 而不是 206
     */
    fun buildDownloadRequest(url: String, rangeStart: Long, etag: String?): Request {
        val builder = Request.Builder()
            .url(url)
            .get()
            .header("Accept-Encoding", "identity")
        if (rangeStart > 0L) {
            builder.header("Range", "bytes=$rangeStart-")
            if (!etag.isNullOrBlank()) {
                builder.header("If-Range", etag)
            }
        }
        return builder.build()
    }

    /**
     * 构造多连接分段请求：固定左闭右开区间 `[startByte, endExclusive)` → HTTP 闭区间 `bytes=start-endExclusive-1`。
     * 使用强 ETag 作为 If-Range，禁止弱 ETag。
     */
    fun buildRangeRequest(url: String, startByte: Long, endExclusive: Long, etag: String?): Request {
        val httpEnd = endExclusive - 1
        val builder = Request.Builder()
            .url(url)
            .get()
            .header("Accept-Encoding", "identity")
            .header("Range", "bytes=$startByte-$httpEnd")
        if (!etag.isNullOrBlank() && !etag.startsWith("W/")) {
            builder.header("If-Range", etag)
        }
        return builder.build()
    }

    /** 构造 Range 能力探测请求：`GET` + `Range: bytes=0-0` + `Accept-Encoding: identity` */
    fun buildProbeRequest(url: String): Request =
        Request.Builder()
            .url(url)
            .get()
            .header("Accept-Encoding", "identity")
            .header("Range", "bytes=0-0")
            .build()
}
