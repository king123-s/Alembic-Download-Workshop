package com.example.downloadmanager.data.engine

import com.example.downloadmanager.data.database.DownloadChunkEntity
import com.example.downloadmanager.data.database.DownloadDao
import com.example.downloadmanager.data.database.DownloadEntity
import com.example.downloadmanager.data.database.DownloadSegmentEntity
import com.example.downloadmanager.data.database.SegmentChunkDao
import com.example.downloadmanager.data.disk.DiskSpaceChecker
import com.example.downloadmanager.data.disk.DiskSpaceException
import com.example.downloadmanager.data.network.ContentRangeParser
import com.example.downloadmanager.data.network.DownloadHttpClient
import com.example.downloadmanager.data.network.ProbeInfo
import com.example.downloadmanager.data.network.ResourceProbe
import com.example.downloadmanager.data.settings.SettingsStore
import com.example.downloadmanager.domain.model.ChunkStatus
import com.example.downloadmanager.domain.model.EngineMode
import com.example.downloadmanager.domain.model.SchedulerMode
import com.example.downloadmanager.worker.DownloadControl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/** 多连接分段下载的降级原因 */
enum class FallbackReason {
    RANGE_UNSUPPORTED,
    TOO_SMALL,
    NO_STRONG_VALIDATOR,
    SERVER_IGNORED_RANGE
}

/** 引擎执行结果 */
sealed interface EngineResult {
    data class Success(val fileBytes: Long, val totalBytes: Long, val checksumSha256: String?) : EngineResult
    data class Fallback(val reason: FallbackReason) : EngineResult
    data class Failure(val error: Throwable, val permanent: Boolean) : EngineResult
    data object Interrupted : EngineResult
}

/**
 * 多连接分段下载引擎。
 *
 * 职责：探测资源 → 决定是否多连接准入 → 规划 Segment/Chunk → 多协程并发领取 Chunk →
 * positional FileChannel 写入 → 失败重试与 Work Stealing → 完成/降级判定。
 *
 * 引擎不持有 Activity/View，不直接写终态（COMPLETED / PAUSED / FAILED 由 Worker 负责），
 * 只通过 [EngineResult] 返回结果；进度通过 DAO 节流落库。
 */
@Singleton
class SegmentedDownloadEngine @Inject constructor(
    private val dao: DownloadDao,
    private val chunkDao: SegmentChunkDao,
    private val httpClient: DownloadHttpClient,
    private val probe: ResourceProbe,
    private val scheduler: ChunkScheduler,
    private val budget: ConnectionBudgetManager,
    private val control: DownloadControl,
    private val diskSpaceChecker: DiskSpaceChecker,
    private val bandwidthLimiter: BandwidthLimiter,
    private val settingsStore: SettingsStore
) {

    suspend fun download(
        task: DownloadEntity,
        tempFile: File,
        settings: DownloadEngineSettings
    ): EngineResult {
        val info = probe.probe(task.url)
        val wasMulti = task.engineMode == EngineMode.MULTI_RANGE

        // 用户强制单连接：直接降级，跳过自动多连接分段（保留现有成熟算法，仅按用户偏好覆盖）
        if (settings.forceSingleConnection) {
            if (wasMulti) {
                if (tempFile.exists() && !tempFile.delete()) {
                    return EngineResult.Failure(IOException("无法清理临时文件"), permanent = false)
                }
                chunkDao.deleteChunks(task.id)
                chunkDao.deleteSegments(task.id)
                dao.resetForRestart(task.id, info.totalBytes, info.strongEtag, System.currentTimeMillis())
            }
            dao.markEngineSingle(task.id, info.supportsRange, System.currentTimeMillis())
            return EngineResult.Fallback(FallbackReason.RANGE_UNSUPPORTED)
        }

        // 已有分段进度时，探测失败（网络异常 / 非 200/206）不能当作"不支持 Range"，
        // 否则会误删预分配文件与分段进度。
        if (ResumeDecision.shouldFailProbe(info.failed, wasMulti)) {
            return EngineResult.Failure(IOException("资源探测失败，请重试"), permanent = false)
        }

        // 全局限速：先按本次快照设置，运行中由控制器周期读取最新设置（动态生效）
        bandwidthLimiter.setRate(settings.maxDownloadSpeedBytesPerSecond)

        // ---------- 多连接准入判定 ----------
        val fallback = eligibilityFallback(info, settings)
        if (fallback != null) {
            if (wasMulti) {
                // 降级前丢弃预分配到完整大小的临时文件与旧分段，避免残缺文件被误判完成
                if (tempFile.exists() && !tempFile.delete()) {
                    return EngineResult.Failure(IOException("无法清理临时文件"), permanent = false)
                }
                chunkDao.deleteChunks(task.id)
                chunkDao.deleteSegments(task.id)
                dao.resetForRestart(task.id, info.totalBytes, info.strongEtag, System.currentTimeMillis())
            }
            dao.markEngineSingle(task.id, info.supportsRange, System.currentTimeMillis())
            return EngineResult.Fallback(fallback)
        }

        // 恢复：回收上一轮遗留的 RUNNING / FAILED Chunk
        chunkDao.resetRecoverableChunks(task.id)

        val existingChunks = chunkDao.getChunks(task.id)
        val sameVersion = ResumeDecision.sameVersion(
            taskStrongEtag = task.strongEtag,
            infoStrongEtag = info.strongEtag,
            taskLastModified = task.lastModified,
            infoLastModified = info.lastModified
        )
        val canResume = ResumeDecision.canResume(
            engineMode = task.engineMode,
            hasChunks = existingChunks.isNotEmpty(),
            tempFileExists = tempFile.exists(),
            tempFileLength = if (tempFile.exists()) tempFile.length() else 0L,
            infoTotalBytes = info.totalBytes,
            taskTotalBytes = task.totalBytes,
            sameVersion = sameVersion
        )

        // ---------- 磁盘预检查（新任务 & 恢复任务统一入口） ----------
        // 已下载字节优先取 Chunk 有效进度（异常值钳制）；资源已变化需重下时按 0 计算。
        val alreadyDownloaded = if (canResume) {
            existingChunks.sumOf { it.downloadedBytes.coerceIn(0L, it.endExclusive - it.startByte) }
        } else {
            0L
        }
        val remainingBytes = (info.totalBytes - alreadyDownloaded).coerceAtLeast(0L)
        try {
            diskSpaceChecker.ensureAvailable(tempFile.parentFile, remainingBytes)
        } catch (e: DiskSpaceException) {
            return EngineResult.Failure(e, permanent = false)
        }

        val writer = FileChannelWriter(tempFile)
        try {
            val segments: List<DownloadSegmentEntity>
            val chunks: List<DownloadChunkEntity>

            if (canResume) {
                writer.setLength(info.totalBytes)
                segments = chunkDao.getSegments(task.id)
                chunks = existingChunks
            } else {
                // 全新规划 / 资源已变化：清理旧分段并从零开始
                chunkDao.deleteChunks(task.id)
                chunkDao.deleteSegments(task.id)
                dao.resetForRestart(task.id, info.totalBytes, info.strongEtag, System.currentTimeMillis())
                writer.setLength(0L)
                writer.setLength(info.totalBytes)

                val plan = SegmentPlanner.plan(info.totalBytes, settings.maxConnectionsPerTask, settings.minSplitSizeBytes)
                val segEntities = plan.segments.map {
                    DownloadSegmentEntity(
                        taskId = task.id,
                        segmentIndex = it.index,
                        startByte = it.startByte,
                        endExclusive = it.endExclusive
                    )
                }
                val segWithIds = segEntities.map { it.copy(id = chunkDao.insertSegment(it)) }
                val segIdByIndex = segWithIds.associateBy { it.segmentIndex }
                val chunkEntities = plan.chunks.map { c ->
                    DownloadChunkEntity(
                        taskId = task.id,
                        segmentId = segIdByIndex.getValue(c.segmentIndex).id,
                        chunkIndex = c.chunkIndex,
                        startByte = c.startByte,
                        endExclusive = c.endExclusive
                    )
                }
                chunkDao.insertChunks(chunkEntities)
                segments = segWithIds
                chunks = chunkEntities
            }

            dao.markPlanInfo(
                id = task.id,
                strongEtag = info.strongEtag,
                lastModified = info.lastModified,
                finalUrl = info.finalUrl,
                engineMode = EngineMode.MULTI_RANGE,
                schedulerMode = settings.schedulerMode,
                segmentCount = segments.size,
                maxConnections = settings.maxConnectionsPerTask,
                totalBytes = info.totalBytes,
                now = System.currentTimeMillis()
            )

            val result = runDownload(task, info, settings, writer, chunks, segments)
            writer.force(true)

            return when (result) {
                is RunResult.ServerIgnoredRange -> {
                    chunkDao.deleteChunks(task.id)
                    chunkDao.deleteSegments(task.id)
                    // 丢弃已预分配的临时文件，避免单连接按文件长度续传时被误判完成
                    if (tempFile.exists() && !tempFile.delete()) {
                        return EngineResult.Failure(IOException("无法清理临时文件"), permanent = false)
                    }
                    dao.markEngineSingle(task.id, true, System.currentTimeMillis())
                    EngineResult.Fallback(FallbackReason.SERVER_IGNORED_RANGE)
                }
                RunResult.Interrupted -> EngineResult.Interrupted
                is RunResult.Failed -> EngineResult.Failure(result.error, result.permanent)
                RunResult.Completed -> {
                    val size = writer.size()
                    if (size != info.totalBytes) {
                        EngineResult.Failure(IOException("文件长度校验失败：$size / ${info.totalBytes}"), false)
                    } else {
                        // 完成校验：流式计算 SHA-256，若服务器提供摘要则比对
                        val hash = Sha256.computeHex(tempFile)
                        val expected = info.checksumSha256
                        if (expected != null && (hash == null || !expected.equals(hash, ignoreCase = true))) {
                            EngineResult.Failure(IOException("SHA-256 校验失败"), false)
                        } else {
                            EngineResult.Success(size, info.totalBytes, hash)
                        }
                    }
                }
            }
        } finally {
            writer.close()
        }
    }

    private fun eligibilityFallback(info: ProbeInfo, settings: DownloadEngineSettings): FallbackReason? {
        if (!info.supportsRange || info.totalBytes <= 0L) return FallbackReason.RANGE_UNSUPPORTED
        if (info.totalBytes < settings.minSplitSizeBytes * 2) return FallbackReason.TOO_SMALL
        // 无可靠强验证器：保守降级单连接（RFC 9110 要求合并部分响应需共享强验证器）
        if (info.strongEtag == null && info.lastModified == null) return FallbackReason.NO_STRONG_VALIDATOR
        return null
    }

    // ---------------------------------------------------------------------------------------------
    // 并发执行
    // ---------------------------------------------------------------------------------------------

    private suspend fun runDownload(
        task: DownloadEntity,
        info: ProbeInfo,
        settings: DownloadEngineSettings,
        writer: FileChannelWriter,
        chunks: List<DownloadChunkEntity>,
        segments: List<DownloadSegmentEntity>
    ): RunResult {
        val totalChunks = chunks.size
        val completed = AtomicInteger(chunks.count { it.status == ChunkStatus.COMPLETED })
        val active = AtomicInteger(0)
        val pauseSeen = AtomicInteger(0)
        val serverIgnoredRange = AtomicInteger(0)
        val permanentFailure = AtomicReference<Throwable?>(null)

        val baseBytes = chunks.sumOf { it.downloadedBytes }
        val aggregator = ProgressAggregator(info.totalBytes, baseBytes)
        val adaptive = AdaptiveConcurrency()
        val maxConnections = settings.maxConnectionsPerTask.coerceAtLeast(1)

        coroutineScope {
            // 控制器：进度落库 + 自适应采样（在所有 Chunk 完成 / 出错 / 暂停后退出）
            launch {
                var lastPersist = 0L
                var peakSpeed = 0L
                while (
                    completed.get() < totalChunks &&
                    pauseSeen.get() == 0 &&
                    serverIgnoredRange.get() == 0 &&
                    permanentFailure.get() == null
                ) {
                    if (control.isPauseRequested(task.id)) {
                        pauseSeen.set(1)
                        break
                    }
                    val now = System.currentTimeMillis()
                    // 动态读取最新限速设置（运行中的任务即时生效）
                    bandwidthLimiter.setRate(settingsStore.settings().maxDownloadSpeedBytesPerSecond)
                    val speed = aggregator.sampleSpeed(now)
                    if (speed > peakSpeed) peakSpeed = speed
                    if (settings.adaptiveConcurrencyEnabled) {
                        adaptive.onSample(speed, now)
                    }
                    if (now - lastPersist >= PERSIST_INTERVAL_MS) {
                        lastPersist = now
                        dao.updateEngineProgress(
                            id = task.id,
                            downloadedBytes = aggregator.downloadedBytes().coerceAtMost(info.totalBytes),
                            totalBytes = info.totalBytes,
                            progress = aggregator.progress(),
                            activeConnections = active.get(),
                            peakSpeedBps = peakSpeed,
                            now = now
                        )
                    }
                    delay(PERSIST_INTERVAL_MS / 2)
                }
            }

            // 工作协程：数量 = 连接上限，但实际并发由 active 计数与自适应目标共同限制
            repeat(maxConnections) { index ->
                launch {
                    workerLoop(
                        task = task,
                        info = info,
                        settings = settings,
                        writer = writer,
                        aggregator = aggregator,
                        adaptive = adaptive,
                        preferredSegmentId = segments[index % segments.size].id,
                        workerId = "worker-$index",
                        maxConnections = maxConnections,
                        totalChunks = totalChunks,
                        completed = completed,
                        active = active,
                        pauseSeen = pauseSeen,
                        serverIgnoredRange = serverIgnoredRange,
                        permanentFailure = permanentFailure
                    )
                }
            }
        }

        return when {
            serverIgnoredRange.get() == 1 -> RunResult.ServerIgnoredRange
            pauseSeen.get() == 1 || control.isPauseRequested(task.id) -> RunResult.Interrupted
            permanentFailure.get() != null -> RunResult.Failed(permanentFailure.get()!!, true)
            completed.get() == totalChunks -> RunResult.Completed
            else -> RunResult.Failed(IOException("下载未完成（完成 ${completed.get()}/$totalChunks 个 Chunk）"), false)
        }
    }

    private suspend fun workerLoop(
        task: DownloadEntity,
        info: ProbeInfo,
        settings: DownloadEngineSettings,
        writer: FileChannelWriter,
        aggregator: ProgressAggregator,
        adaptive: AdaptiveConcurrency,
        preferredSegmentId: Long,
        workerId: String,
        maxConnections: Int,
        totalChunks: Int,
        completed: AtomicInteger,
        active: AtomicInteger,
        pauseSeen: AtomicInteger,
        serverIgnoredRange: AtomicInteger,
        permanentFailure: AtomicReference<Throwable?>
    ) {
        while (true) {
            if (control.isPauseRequested(task.id)) {
                pauseSeen.compareAndSet(0, 1)
                break
            }
            if (serverIgnoredRange.get() == 1 || permanentFailure.get() != null) break
            val remaining = totalChunks - completed.get()
            if (remaining <= 0) break

            val allowed = if (settings.adaptiveConcurrencyEnabled) {
                adaptive.desired(maxConnections, remaining)
            } else {
                maxConnections
            }
            if (!tryActivate(active, allowed)) {
                delay(ACTIVATION_POLL_MS)
                continue
            }

            val chunk = scheduler.claim(task.id, preferredSegmentId, settings.schedulerMode, workerId, System.currentTimeMillis())
            if (chunk == null) {
                active.decrementAndGet()
                break
            }

            try {
                when (val outcome = downloadChunk(task, info, settings, writer, aggregator, adaptive, chunk)) {
                    ChunkOutcome.Completed -> {
                        chunkDao.markChunkCompleted(chunk.id, chunk.endExclusive - chunk.startByte)
                        completed.incrementAndGet()
                    }
                    ChunkOutcome.ServerIgnoredRange -> {
                        serverIgnoredRange.set(1)
                        control.cancelAll(task.id)
                        break
                    }
                    ChunkOutcome.Paused -> {
                        pauseSeen.set(1)
                        break
                    }
                    is ChunkOutcome.Permanent -> {
                        chunkDao.markChunkFailed(chunk.id, ChunkErrorPolicy.classify(outcome.error).code, null)
                        permanentFailure.compareAndSet(null, outcome.error)
                        break
                    }
                }
            } finally {
                active.decrementAndGet()
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 单个 Chunk 下载（含内部重试）
    // ---------------------------------------------------------------------------------------------

    private suspend fun downloadChunk(
        task: DownloadEntity,
        info: ProbeInfo,
        settings: DownloadEngineSettings,
        writer: FileChannelWriter,
        aggregator: ProgressAggregator,
        adaptive: AdaptiveConcurrency,
        chunk: DownloadChunkEntity
    ): ChunkOutcome {
        val endExclusive = chunk.endExclusive
        val chunkLength = endExclusive - chunk.startByte
        // 边界保护：对异常的持久化进度做钳制，避免越界写入或误判完成
        val safeDownloaded = chunk.downloadedBytes.coerceIn(0L, chunkLength)
        var resumeFrom = chunk.startByte + safeDownloaded
        // 可靠已写偏移：streamToFile 每次写成功后推进；IOException 时用其值恢复，避免重试重复下载
        val writtenRef = AtomicLong(resumeFrom)

        var attempt = 0
        while (true) {
            coroutineContext.ensureActive()
            if (control.isPauseRequested(task.id)) return ChunkOutcome.Paused
            if (endExclusive - resumeFrom <= 0L) return ChunkOutcome.Completed

            // 单次 HTTP 尝试期间持有连接名额；退避等待前立即释放，避免慢连接占用全局名额
            budget.acquire()
            var response: Response? = null
            var terminal: ChunkOutcome? = null
            var nextResumeFrom = resumeFrom
            var backoffMs = -1L
            try {
                val request = httpClient.buildRangeRequest(task.url, resumeFrom, endExclusive, info.strongEtag)
                val call = httpClient.client.newCall(request)
                control.registerCall(task.id, call)
                try {
                    response = call.execute()
                    when (response.code) {
                        HttpURLConnection.HTTP_PARTIAL -> {
                            val verifyError = verifyPartial(response, resumeFrom, endExclusive, info)
                            if (verifyError != null) {
                                if (!verifyError.retryable || attempt >= settings.maxRetriesPerChunk) {
                                    terminal = ChunkOutcome.Permanent(IOException(verifyError.code))
                                } else {
                                    backoffMs = verifyError.backoffMs
                                }
                            } else {
                                val written = streamToFile(response, writer, chunk, resumeFrom, endExclusive, aggregator, writtenRef)
                                when {
                                    control.isPauseRequested(task.id) -> terminal = ChunkOutcome.Paused
                                    written >= endExclusive -> terminal = ChunkOutcome.Completed
                                    attempt >= settings.maxRetriesPerChunk ->
                                        terminal = ChunkOutcome.Permanent(IOException("响应提前结束"))
                                    else -> {
                                        // 响应提前结束：从已写位置继续重试
                                        nextResumeFrom = written
                                        backoffMs = SHORT_RESPONSE_BACKOFF_MS
                                    }
                                }
                            }
                        }
                        HttpURLConnection.HTTP_OK -> terminal = ChunkOutcome.ServerIgnoredRange
                        else -> {
                            val cls = ChunkErrorPolicy.classify(response.code, response.header("Retry-After"))
                            if (!cls.retryable || attempt >= settings.maxRetriesPerChunk) {
                                terminal = ChunkOutcome.Permanent(IOException(cls.code))
                            } else {
                                if (cls.hostCooldown) {
                                    adaptive.onHostCooldown(System.currentTimeMillis(), cls.backoffMs)
                                }
                                backoffMs = cls.backoffMs
                            }
                        }
                    }
                } finally {
                    control.unregisterCall(task.id, call)
                    closeQuietly(response)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                coroutineContext.ensureActive()
                // 磁盘不足：保留已写入进度，立即停止该 Chunk（不重试），任务级安全失败
                if (e is DiskSpaceException) {
                    terminal = ChunkOutcome.Permanent(e)
                } else if (DiskSpaceChecker.isDiskFull(e)) {
                    val dir = File(task.tempFilePath).parentFile
                    terminal = ChunkOutcome.Permanent(DiskSpaceException(diskSpaceChecker.availableBytes(dir)))
                } else {
                    // 网络/写入异常：以「最后成功写到的可靠偏移」为准继续重试，
                    // 并同步一次 DB 进度，保证「文件实际写入」与「Chunk 记录」严格一致。
                    nextResumeFrom = writtenRef.get()
                    chunkDao.updateChunkProgress(chunk.id, nextResumeFrom - chunk.startByte)
                    if (control.isPauseRequested(task.id)) {
                        terminal = ChunkOutcome.Paused
                    } else {
                        val cls = ChunkErrorPolicy.classify(e)
                        if (!cls.retryable || attempt >= settings.maxRetriesPerChunk) {
                            terminal = ChunkOutcome.Permanent(e)
                        } else {
                            backoffMs = cls.backoffMs
                        }
                    }
                }
            } finally {
                budget.release()
            }

            terminal?.let { return it }
            if (backoffMs > 0L) {
                resumeFrom = nextResumeFrom
                attempt++
                delay(backoffMs)
                continue
            }
            // 所有分支都应已设置 terminal 或 backoffMs，走到这里属于防御性兜底
            return ChunkOutcome.Permanent(IOException("未预期的下载状态"))
        }
    }

    /** 校验 206 响应：Content-Range 起点/终点/总长与请求严格一致。 */
    private fun verifyPartial(
        response: Response,
        startByte: Long,
        endExclusive: Long,
        info: ProbeInfo
    ): ChunkErrorClassification? {
        val range = ContentRangeParser.parse(response.header("Content-Range"))
            ?: return ChunkErrorClassification("BAD_CONTENT_RANGE", false, 0L, false)
        if (range.start != startByte || range.end != endExclusive - 1) {
            return ChunkErrorClassification("RANGE_MISMATCH", true, 1000L, false)
        }
        if (range.total != null && range.total != info.totalBytes) {
            return ChunkErrorClassification("TOTAL_MISMATCH", true, 1000L, false)
        }
        val etag = response.header("ETag")?.trim()
        if (etag != null && info.strongEtag != null && !etag.startsWith("W/") && etag != info.strongEtag) {
            return ChunkErrorClassification("ETAG_CHANGED", false, 0L, false)
        }
        return null
    }

    /**
     * 流式读取响应体并按绝对偏移写入文件。
     *
     * @param writtenRef 可靠已写绝对偏移（每次写成功后推进；异常时由调用方读取以恢复）
     * @return 本次完成后已写到的绝对文件偏移（可能小于 [endExclusive]，表示响应提前结束）。
     * @throws IOException 网络读取/写入失败（可靠偏移由 [writtenRef] 兜底，重试时幂等覆盖）。
     */
    private suspend fun streamToFile(
        response: Response,
        writer: FileChannelWriter,
        chunk: DownloadChunkEntity,
        startByte: Long,
        endExclusive: Long,
        aggregator: ProgressAggregator,
        writtenRef: AtomicLong
    ): Long {
        val body = response.body ?: throw IOException("空响应体")
        val buffer = java.nio.ByteBuffer.allocate(BUFFER_SIZE)
        var lastChunkPersist = 0L
        var lastChunkBytes = 0L

        writtenRef.set(startByte)

        body.byteStream().use { input ->
            while (true) {
                coroutineContext.ensureActive()
                if (control.isPauseRequested(chunk.taskId)) break
                val position = writtenRef.get()
                buffer.clear()
                val read = input.read(buffer.array(), 0, buffer.capacity())
                if (read == -1) break
                buffer.limit(read)
                buffer.position(0)
                // 边界保护：绝不越过本 Chunk 的 endExclusive
                val allowed = (endExclusive - position).coerceAtMost(read.toLong()).toInt()
                if (allowed <= 0) break
                if (allowed < read) buffer.limit(allowed)

                // 全局限速：消费本次实际要写入的字节数对应令牌（0 = 不限速，立即返回）
                bandwidthLimiter.acquire(allowed.toLong())

                // 每次 FileChannel.write 成功写入 n 字节后立即回调：即使随后抛异常，已落盘字节也不丢失，
                // writtenRef 与 aggregator 都会精确反映实际写入量，避免重试重复下载与重复累计。
                writer.writeRange(position, buffer) { n ->
                    writtenRef.addAndGet(n.toLong())
                    aggregator.add(n.toLong())
                }

                val now = System.currentTimeMillis()
                val writtenInChunk = writtenRef.get() - chunk.startByte
                if (now - lastChunkPersist >= PERSIST_INTERVAL_MS ||
                    writtenInChunk - lastChunkBytes >= PERSIST_BYTES_INTERVAL
                ) {
                    lastChunkPersist = now
                    lastChunkBytes = writtenInChunk
                    chunkDao.updateChunkProgress(chunk.id, writtenInChunk)
                }
            }
        }

        chunkDao.updateChunkProgress(chunk.id, writtenRef.get() - chunk.startByte)
        return writtenRef.get()
    }

    private fun tryActivate(active: AtomicInteger, allowed: Int): Boolean {
        while (true) {
            val cur = active.get()
            if (cur >= allowed) return false
            if (active.compareAndSet(cur, cur + 1)) return true
        }
    }

    private fun closeQuietly(response: Response?) {
        runCatching { response?.close() }
    }

    private sealed interface ChunkOutcome {
        object Completed : ChunkOutcome
        object ServerIgnoredRange : ChunkOutcome
        object Paused : ChunkOutcome
        data class Permanent(val error: Throwable) : ChunkOutcome
    }

    private sealed interface RunResult {
        object Completed : RunResult
        object ServerIgnoredRange : RunResult
        object Interrupted : RunResult
        data class Failed(val error: Throwable, val permanent: Boolean) : RunResult
    }

    companion object {
        private const val BUFFER_SIZE = 64 * 1024
        private const val PERSIST_INTERVAL_MS = 500L
        private const val PERSIST_BYTES_INTERVAL = 256L * 1024
        private const val ACTIVATION_POLL_MS = 40L
        private const val SHORT_RESPONSE_BACKOFF_MS = 1000L
    }
}
