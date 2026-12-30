package com.example.downloadmanager.data.engine

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.downloadmanager.data.database.DownloadDao
import com.example.downloadmanager.data.database.DownloadDatabase
import com.example.downloadmanager.data.database.DownloadEntity
import com.example.downloadmanager.data.database.SegmentChunkDao
import com.example.downloadmanager.data.disk.DiskSpaceChecker
import com.example.downloadmanager.data.network.DownloadHttpClient
import com.example.downloadmanager.data.network.ResourceProbe
import com.example.downloadmanager.data.settings.SettingsStore
import com.example.downloadmanager.domain.model.DownloadStatus
import com.example.downloadmanager.domain.model.EngineMode
import com.example.downloadmanager.worker.DownloadControl
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest

/**
 * 下载引擎端到端集成测试（Robolectric + 内存 Room + MockWebServer）。
 * 验证真实 HTTP 请求、分段下载、文件写入与最终 SHA-256 一致性。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class EngineIntegrationTest {

    private lateinit var server: MockWebServer
    private lateinit var db: DownloadDatabase
    private lateinit var dao: DownloadDao
    private lateinit var chunkDao: SegmentChunkDao
    private lateinit var control: DownloadControl
    private lateinit var engine: SegmentedDownloadEngine
    private lateinit var tempDir: File
    private lateinit var httpClient: DownloadHttpClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()

        val app: Context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, DownloadDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.downloadDao()
        chunkDao = db.segmentChunkDao()

        httpClient = DownloadHttpClient()
        control = DownloadControl()
        engine = SegmentedDownloadEngine(
            dao = dao,
            chunkDao = chunkDao,
            httpClient = httpClient,
            probe = ResourceProbe(httpClient),
            scheduler = ChunkScheduler(chunkDao),
            budget = ConnectionBudgetManager(),
            control = control,
            diskSpaceChecker = DiskSpaceChecker(),
            bandwidthLimiter = BandwidthLimiter(),
            settingsStore = SettingsStore(app)
        )

        tempDir = File.createTempFile("download", "").apply { delete(); mkdirs() }
    }

    @After
    fun tearDown() {
        server.shutdown()
        db.close()
        if (::tempDir.isInitialized) tempDir.deleteRecursively()
    }

    // ---------------------------------------------------------------------------------------------
    // A. 正常下载
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `多连接下载完成且 SHA256 一致`() = runBlocking {
        val bytes = ByteArray(512 * 1024) { (it % 251).toByte() }
        server.dispatcher = RangeDispatcher(bytes, etag = "\"v1\"")

        val temp = File(tempDir, "f.bin.part")
        val final = File(tempDir, "f.bin")
        val taskId = dao.insert(newTask(server.url("/f.bin").toString(), temp, final))
        val task = dao.getById(taskId)!!

        val result = engine.download(task, temp, settings(connections = 4, minSplit = 64 * 1024))

        assertTrue("期望成功，实际 $result", result is EngineResult.Success)
        val success = result as EngineResult.Success
        assertEquals(bytes.size.toLong(), success.fileBytes)
        assertEquals(sha256Hex(bytes), success.checksumSha256)
        assertEquals(bytes.size.toLong(), temp.length())

        // 全部分段完成
        val chunks = chunkDao.getChunks(taskId)
        assertTrue(chunks.isNotEmpty())
        assertTrue(chunks.all { it.status == com.example.downloadmanager.domain.model.ChunkStatus.COMPLETED })
    }

    @Test
    fun `服务器不支持 Range 时降级`() = runBlocking {
        server.dispatcher = NoRangeDispatcher(ByteArray(1024))

        val temp = File(tempDir, "f.bin.part")
        val final = File(tempDir, "f.bin")
        val taskId = dao.insert(newTask(server.url("/f.bin").toString(), temp, final))
        val task = dao.getById(taskId)!!

        val result = engine.download(task, temp, settings())

        assertTrue("期望降级，实际 $result", result is EngineResult.Fallback)
    }

    // ---------------------------------------------------------------------------------------------
    // B. 断点续传
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `重置单个分段后按已下载进度续传`() = runBlocking {
        val bytes = ByteArray(256 * 1024) { (it % 251).toByte() }
        server.dispatcher = RangeDispatcher(bytes, etag = "\"v1\"")

        val temp = File(tempDir, "f.bin.part")
        val final = File(tempDir, "f.bin")
        val taskId = dao.insert(newTask(server.url("/f.bin").toString(), temp, final))
        val task = dao.getById(taskId)!!

        // 第一次完整下载
        val first = engine.download(task, temp, settings(connections = 2, minSplit = 64 * 1024))
        assertTrue("首次下载失败：$first", first is EngineResult.Success)

        // 模拟中断：把第一个分段重置为待处理，其余保留完成
        val chunks = chunkDao.getChunks(taskId)
        chunkDao.resetChunk(chunks.first().id)

        val updatedTask = dao.getById(taskId)!!
        val second = engine.download(updatedTask, temp, settings(connections = 2, minSplit = 64 * 1024))

        assertTrue("续传失败：$second", second is EngineResult.Success)
        assertEquals(sha256Hex(bytes), (second as EngineResult.Success).checksumSha256)
        assertEquals(bytes.size.toLong(), temp.length())
    }

    // ---------------------------------------------------------------------------------------------
    // C. 分段异常
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `额外连接返回 403 时任务失败`() = runBlocking {
        val bytes = ByteArray(256 * 1024) { (it % 251).toByte() }
        server.dispatcher = ChunkStatusDispatcher(bytes, failCode = 403)

        val temp = File(tempDir, "f.bin.part")
        val final = File(tempDir, "f.bin")
        val taskId = dao.insert(newTask(server.url("/f.bin").toString(), temp, final))
        val task = dao.getById(taskId)!!

        val result = engine.download(task, temp, settings(connections = 4, minSplit = 64 * 1024))

        assertTrue("期望失败，实际 $result", result is EngineResult.Failure)
    }

    @Test
    fun `额外连接首次 429 后重试完成`() = runBlocking {
        val bytes = ByteArray(256 * 1024) { (it % 251).toByte() }
        server.dispatcher = RetryOnceDispatcher(bytes, firstCode = 429)

        val temp = File(tempDir, "f.bin.part")
        val final = File(tempDir, "f.bin")
        val taskId = dao.insert(newTask(server.url("/f.bin").toString(), temp, final))
        val task = dao.getById(taskId)!!

        val result = engine.download(task, temp, settings(connections = 4, minSplit = 64 * 1024))

        assertTrue("期望成功，实际 $result", result is EngineResult.Success)
        assertEquals(sha256Hex(bytes), (result as EngineResult.Success).checksumSha256)
    }

    // ---------------------------------------------------------------------------------------------
    // 工具
    // ---------------------------------------------------------------------------------------------

    private fun newTask(url: String, temp: File, final: File): DownloadEntity =
        DownloadEntity(
            url = url,
            fileName = final.name,
            filePath = final.absolutePath,
            tempFilePath = temp.absolutePath,
            status = DownloadStatus.DOWNLOADING,
            totalBytes = -1L,
            downloadedBytes = 0L,
            progress = 0,
            createdAt = 0L,
            updatedAt = 0L,
            errorMessage = null,
            etag = null,
            engineMode = EngineMode.SINGLE
        )

    private fun settings(connections: Int = 4, minSplit: Int = 64 * 1024): DownloadEngineSettings =
        DownloadEngineSettings(
            maxConnectionsPerTask = connections,
            maxGlobalConnections = 16,
            adaptiveConcurrencyEnabled = false,
            minSplitSizeBytes = minSplit.toLong(),
            maxRetriesPerChunk = 5,
            schedulerMode = com.example.downloadmanager.domain.model.SchedulerMode.HYBRID_SPEED,
            maxDownloadSpeedBytesPerSecond = 0L
        )

    private fun sha256Hex(bytes: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    /** 支持 Range 的服务端：探测 206、分段 206，带 ETag / Last-Modified */
    private class RangeDispatcher(
        private val bytes: ByteArray,
        private val etag: String
    ) : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val range = request.getHeader("Range") ?: return full()
            val m = Regex("bytes=(\\d*)-(\\d*)").find(range) ?: return MockResponse().setResponseCode(416)
            val total = bytes.size
            val start = m.groupValues[1].toIntOrNull() ?: 0
            var end = m.groupValues[2].toIntOrNull() ?: (total - 1)
            if (end >= total) end = total - 1
            if (start >= total) {
                return MockResponse().setResponseCode(416).setHeader("Content-Range", "bytes */$total")
            }
            val body = bytes.copyOfRange(start, end + 1)
            return MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes $start-$end/$total")
                .setHeader("ETag", etag)
                .setHeader("Last-Modified", "Mon, 30 Dec 2026 10:00:00 GMT")
                .setBody(Buffer().write(body))
        }

        private fun full(): MockResponse = MockResponse()
            .setResponseCode(200)
            .setHeader("ETag", etag)
            .setBody(Buffer().write(bytes))
    }

    /** 完全不支持 Range：探测返回 200 */
    private class NoRangeDispatcher(private val bytes: ByteArray) : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse =
            MockResponse().setResponseCode(200).setBody(Buffer().write(bytes))
    }

    /** 探测成功，但分段请求返回固定错误码（403/503 等） */
    private class ChunkStatusDispatcher(
        private val bytes: ByteArray,
        private val failCode: Int
    ) : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val range = request.getHeader("Range")
            // 探测请求 bytes=0-0 正常返回 206
            if (range == "bytes=0-0") {
                return MockResponse()
                    .setResponseCode(206)
                    .setHeader("Content-Range", "bytes 0-0/${bytes.size}")
                    .setHeader("ETag", "\"v1\"")
                    .setBody(Buffer().write(byteArrayOf(bytes[0])))
            }
            return MockResponse().setResponseCode(failCode)
        }
    }

    /** 第一个分段请求返回 firstCode，其余正常 206（用于 429 重试） */
    private class RetryOnceDispatcher(
        private val bytes: ByteArray,
        private val firstCode: Int
    ) : Dispatcher() {
        private val chunkRequests = java.util.concurrent.atomic.AtomicInteger(0)

        override fun dispatch(request: RecordedRequest): MockResponse {
            val range = request.getHeader("Range")
            if (range == "bytes=0-0") {
                return MockResponse()
                    .setResponseCode(206)
                    .setHeader("Content-Range", "bytes 0-0/${bytes.size}")
                    .setHeader("ETag", "\"v1\"")
                    .setBody(Buffer().write(byteArrayOf(bytes[0])))
            }
            val total = bytes.size
            val m = Regex("bytes=(\\d*)-(\\d*)").find(range ?: "") ?: return MockResponse().setResponseCode(416)
            val start = m.groupValues[1].toIntOrNull() ?: 0
            var end = m.groupValues[2].toIntOrNull() ?: (total - 1)
            if (end >= total) end = total - 1

            if (chunkRequests.getAndIncrement() == 0) {
                return MockResponse()
                    .setResponseCode(firstCode)
                    .setHeader("Retry-After", "1")
            }
            val body = bytes.copyOfRange(start, end + 1)
            return MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes $start-$end/$total")
                .setHeader("ETag", "\"v1\"")
                .setBody(Buffer().write(body))
        }
    }
}
