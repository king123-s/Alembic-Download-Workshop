package com.example.downloadmanager.util

import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.*

data class SpeedTestResult(val downloadMbps: Float, val latencyMs: Long)

/** 4 路并发下载，最长 8 秒或 [maxBytes]，数据只计数、不落盘。返回平均 Mb/s。 */
class SpeedTester(
    private val url: String = "https://speed.cloudflare.com/__down?bytes=25000000",
    private val maxBytes: Long = 200_000_000L,
) {
    suspend fun run(onSample: (Float) -> Unit): SpeedTestResult = coroutineScope {
        val latencyMs = measureLatency()
        val total = AtomicLong()
        val jobs = List(4) {
            launch(Dispatchers.IO) {
                val buf = ByteArray(32 * 1024)
                while (isActive && total.get() < maxBytes) {
                    var c: HttpURLConnection? = null
                    try {
                        c = URL(url).openConnection() as HttpURLConnection
                        c.connectTimeout = 3000
                        c.readTimeout = 3000
                        if (c.responseCode !in 200..299) break
                        c.inputStream.use { input ->
                            while (isActive && total.get() < maxBytes) {
                                val n = input.read(buf)
                                if (n < 0) break
                                total.addAndGet(n.toLong())
                            }
                        }
                    } catch (e: java.io.IOException) {
                        delay(300)
                    } finally {
                        c?.disconnect()
                    }
                }
            }
        }
        val start = System.nanoTime()
        var lastT = start
        var lastB = 0L
        var smooth = 0f
        while (jobs.any { it.isActive } && System.nanoTime() - start < 8_000_000_000L) {
            delay(200)
            val t = System.nanoTime()
            val b = total.get()
            val now = (b - lastB) * 8000f / (t - lastT) // 字节/纳秒 -> Mb/s
            smooth = if (lastB == 0L) now else smooth * .6f + now * .4f
            lastT = t
            lastB = b
            onSample(smooth)
        }
        val avg = total.get() * 8000f / (System.nanoTime() - start)
        jobs.forEach { it.cancel() }
        if (total.get() == 0L) throw java.io.IOException("测速服务器无法访问")
        SpeedTestResult(avg, latencyMs)
    }

    private suspend fun measureLatency(): Long = withContext(Dispatchers.IO) {
        try {
            val connection = URL("https://speed.cloudflare.com/__down?bytes=0").openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 3000
                connection.readTimeout = 3000
                connection.requestMethod = "GET"
                val start = System.nanoTime()
                connection.inputStream.use { it.readBytes() }
                ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(1L)
            } finally {
                connection.disconnect()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            -1L
        }
    }
}
