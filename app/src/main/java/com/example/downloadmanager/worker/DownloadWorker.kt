package com.example.downloadmanager.worker

import android.content.Context
import android.os.SystemClock
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.downloadmanager.data.database.DownloadDao
import com.example.downloadmanager.data.database.DownloadEntity
import com.example.downloadmanager.data.database.SegmentChunkDao
import com.example.downloadmanager.data.disk.DiskSpaceChecker
import com.example.downloadmanager.data.disk.DiskSpaceException
import com.example.downloadmanager.data.engine.BandwidthLimiter
import com.example.downloadmanager.data.engine.DownloadEngineSettings
import com.example.downloadmanager.data.engine.EngineResult
import com.example.downloadmanager.data.engine.SegmentedDownloadEngine
import com.example.downloadmanager.data.engine.Sha256
import com.example.downloadmanager.data.network.ContentRangeParser
import com.example.downloadmanager.data.network.DownloadHttpClient
import com.example.downloadmanager.data.settings.SettingsStore
import com.example.downloadmanager.data.stats.StatsStore
import com.example.downloadmanager.data.storage.DeliveryResult
import com.example.downloadmanager.data.storage.DownloadStorageManager
import com.example.downloadmanager.domain.model.DownloadStatus
import com.example.downloadmanager.domain.model.EngineMode
import com.example.downloadmanager.domain.model.SchedulerMode
import com.example.downloadmanager.domain.model.StorageType
import com.example.downloadmanager.notification.DownloadNotifier
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlin.coroutines.coroutineContext

/**
 * 真正的下载执行者（OkHttp + CoroutineWorker + 流式写文件 + 断点续传）。
 *
 * 职责边界：
 * - 只处理数据库里状态为 DOWNLOADING 的任务；其他状态直接退出（防止旧的/重复的 Work 误执行）；
 * - 把文件写到 `<fileName>.part` 临时文件，下载完整后重命名为最终文件；
 * - 所有状态迁移使用带条件的 UPDATE，受影响行数为 0 时说明任务已被取消/暂停/删除，不再覆盖；
 * - 不吞掉 CancellationException。
 *
 * 暂停协议（不使用 WorkManager.cancel 当暂停）：
 *   Repository.pause() 设置内存暂停标记 → Worker 在写文件循环的缓冲区边界检测到标记 →
 *   跳出循环（use 块 flush 并关闭输入/输出流）→ 把临时文件真实长度、PAUSED 状态写入数据库 →
 *   通知 Repository 暂停完成 → 返回 Result.success()。
 *
 * 取消协议：Repository 先把数据库状态置为 CANCELLED，再 cancelUniqueWork + cancel 活跃 Call。
 *   Worker 无论从 IOException 还是 CancellationException 退出，只要看到状态是 CANCELLED 就清理临时文件。
 */
@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted private val appContext: Context,
    @Assisted params: WorkerParameters,
    private val dao: DownloadDao,
    private val chunkDao: SegmentChunkDao,
    private val httpClient: DownloadHttpClient,
    private val control: DownloadControl,
    private val queue: DownloadQueue,
    private val statsStore: StatsStore,
    private val engine: SegmentedDownloadEngine,
    private val settingsStore: SettingsStore,
    private val diskSpaceChecker: DiskSpaceChecker,
    private val bandwidthLimiter: BandwidthLimiter,
    private val notifier: DownloadNotifier,
    private val storageManager: DownloadStorageManager
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val taskId = inputData.getLong(KEY_TASK_ID, -1L)
        if (taskId <= 0L) return Result.success()

        return try {
            withContext(Dispatchers.IO) {
                // 长时间下载：进入前台执行（setForeground），通知栏展示进行中状态与操作
                val task = dao.getById(taskId)
                if (task != null && task.status == DownloadStatus.DOWNLOADING) {
                    notifier.ensureChannels()
                    setForeground(notifier.foregroundInfo(task))
                }
                // 活动下载耗时：只统计 Worker 真正执行下载的墙钟时间（排队/暂停时间不在本调用内）
                val startRealtime = SystemClock.elapsedRealtime()
                val outcome = runDownload(taskId)
                val activeDelta = SystemClock.elapsedRealtime() - startRealtime
                if (outcome == Outcome.COMPLETED || outcome == Outcome.PAUSED || outcome == Outcome.FAILED) {
                    dao.addActiveTime(taskId, activeDelta.coerceAtLeast(0L))
                }
            }
            // 完成 / 暂停 / 失败 / 取消 / 跳过：都尝试把空闲出来的槽位分配给排队任务（幂等）
            queue.promoteQueued()
            Result.success()
        } catch (ce: CancellationException) {
            // WorkManager 取消了本 Worker（用户取消 / 暂停兜底 / 网络约束不满足被停止）
            withContext(NonCancellable) {
                runCatching { handleCancellation(taskId) }
            }
            // 必须重新抛出，绝不能吞掉 CancellationException
            throw ce
        } catch (t: Throwable) {
            withContext(NonCancellable) {
                runCatching { handleUnexpectedFailure(taskId, t) }
            }
            Result.success()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 主下载流程
    // ---------------------------------------------------------------------------------------------

    private suspend fun runDownload(taskId: Long): Outcome {
        val task = dao.getById(taskId) ?: return Outcome.SKIPPED
        if (task.status != DownloadStatus.DOWNLOADING) return Outcome.SKIPPED

        // 还没真正开始就被请求暂停（例如刚晋升就被暂停）
        if (control.isPauseRequested(taskId)) {
            finalizePaused(taskId, reliableDownloaded(task), task.totalBytes)
            return Outcome.PAUSED
        }

        val tempFile = File(task.tempFilePath)
        val dir = tempFile.parentFile
        if (dir == null || (!dir.exists() && !dir.mkdirs())) {
            handleFailure(taskId, task, IOException("无法创建下载目录"))
            return Outcome.FAILED
        }

        // ---------- 多连接分段下载（自动降级到单连接） ----------
        val engineResult = runCatching {
            engine.download(task, tempFile, engineSettings())
        }.getOrElse { t ->
            if (t is CancellationException) throw t
            handleFailure(taskId, task, t)
            return Outcome.FAILED
        }

        when (engineResult) {
            is EngineResult.Success -> {
                finalizeCompleted(taskId, task, tempFile, engineResult.fileBytes, engineResult.totalBytes, engineResult.checksumSha256)
                return Outcome.COMPLETED
            }
            is EngineResult.Fallback -> {
                // 服务器不支持 Range / 资源无强验证器 / 服务器中途忽略 Range：走既有单连接路径。
                // 重新读取任务：降级时 engineMode 已被置为 SINGLE，避免沿用旧的 MULTI_RANGE。
                val latest = dao.getById(taskId) ?: return Outcome.SKIPPED
                return runSingleConnection(latest, tempFile)
            }
            is EngineResult.Failure -> {
                handleFailure(taskId, task, engineResult.error)
                return Outcome.FAILED
            }
            EngineResult.Interrupted -> {
                val latest = dao.getById(taskId) ?: return Outcome.SKIPPED
                return when (latest.status) {
                    DownloadStatus.CANCELLED -> {
                        cleanupAfterCancel(latest)
                        Outcome.CANCELLED
                    }
                    DownloadStatus.PAUSED -> {
                        finalizePaused(taskId, reliableDownloaded(latest), latest.totalBytes)
                        Outcome.PAUSED
                    }
                    else -> {
                        // 引擎因暂停请求安全停止：落库 PAUSED 并确认
                        finalizePaused(taskId, reliableDownloaded(latest), latest.totalBytes)
                        Outcome.PAUSED
                    }
                }
            }
        }
    }

    /** 多连接引擎运行配置（源自用户设置） */
    private fun engineSettings(): DownloadEngineSettings {
        val s = settingsStore.settings()
        return DownloadEngineSettings(
            maxConnectionsPerTask = s.maxConnections.coerceIn(1, 16),
            maxGlobalConnections = minOf(
                DownloadEngineSettings.GLOBAL_CONNECTION_HARD_CAP,
                s.maxConcurrentTasks * s.maxConnections
            ),
            adaptiveConcurrencyEnabled = s.adaptiveScheduling,
            minSplitSizeBytes = s.minSplitSizeMB.toLong() * 1024L * 1024L,
            maxRetriesPerChunk = 5,
            schedulerMode = SchedulerMode.HYBRID_SPEED,
            maxDownloadSpeedBytesPerSecond = s.maxDownloadSpeedBytesPerSecond,
            forceSingleConnection = s.forceSingleConnection
        )
    }

    /**
     * 单连接流式下载（原有路径，作为 fallback 与回归基线）。
     * 服务器不支持 Range、资源无强验证器或分段下载失败降级时使用。
     */
    private suspend fun runSingleConnection(task: DownloadEntity, tempFile: File): Outcome {
        var current = task
        val taskId = current.id

        // 单连接路径同样应用全局限速：开始前设置，下载中在节流落库点动态刷新
        bandwidthLimiter.setRate(settingsStore.settings().maxDownloadSpeedBytesPerSecond)

        var attempt = 0
        while (true) {
            attempt++
            val existing = if (tempFile.exists()) tempFile.length() else 0L
            val request = httpClient.buildDownloadRequest(current.url, existing, current.etag)
            val call = httpClient.client.newCall(request)
            var response: Response? = null
            control.registerCall(taskId, call)
            try {
                response = call.execute()
                val code = response.code
                when {
                    // ---------- 206：服务器接受了 Range，校验偏移后追加写入 ----------
                    code == HttpURLConnection.HTTP_PARTIAL && existing > 0L -> {
                        val range = ContentRangeParser.parse(response.header("Content-Range"))
                        if (range?.start == null || range.start != existing) {
                            // 响应与本地偏移对不上：不可信，丢弃本次响应并从头下载
                            if (attempt >= MAX_ATTEMPTS) throw IOException("服务器返回了无法校验的 Content-Range")
                            if (resetToZero(taskId, tempFile, -1L, null) == null) return staleOutcome(taskId)
                            current = dao.getById(taskId) ?: return Outcome.SKIPPED
                            continue
                        }
                        val total = range.total ?: current.totalBytes
                        val etag = response.header("ETag") ?: current.etag
                        // 磁盘预检查：续传只需剩余空间
                        if (total > 0L) {
                            diskSpaceChecker.ensureAvailable(tempFile.parentFile, (total - existing).coerceAtLeast(0L))
                        }
                        val result = consumeBody(taskId, current, response, tempFile, append = true, startOffset = existing, totalBytes = total, etag = etag)
                        return handleStreamEnd(taskId, current, tempFile, result, total)
                    }

                    // ---------- 200：服务器不支持 Range（或 If-Range 校验失败，文件已变化）→ 必须整文件重新下载并覆盖，绝不能追加 ----------
                    code == HttpURLConnection.HTTP_OK -> {
                        val body = response.body
                        val total = body?.contentLength() ?: -1L // 未知长度时为 -1
                        val etag = response.header("ETag")
                        // 磁盘预检查：重新下载需完整空间（未知大小跳过）
                        if (total > 0L) {
                            diskSpaceChecker.ensureAvailable(tempFile.parentFile, total)
                        }
                        val fresh = resetToZero(taskId, tempFile, total, etag) ?: return staleOutcome(taskId)
                        current = fresh
                        val result = consumeBody(taskId, current, response, tempFile, append = false, startOffset = 0L, totalBytes = total, etag = etag)
                        return handleStreamEnd(taskId, current, tempFile, result, total)
                    }

                    // ---------- 416：Range 越界。可能是本地临时文件已经完整（上次下完没来得及写状态）或文件损坏 ----------
                    code == HTTP_RANGE_NOT_SATISFIABLE && existing > 0L -> {
                        val total = ContentRangeParser.parseUnsatisfiedTotal(response.header("Content-Range")) ?: current.totalBytes
                        if (total > 0L && existing >= total) {
                            finalizeCompleted(taskId, current, tempFile, existing, total)
                            return Outcome.COMPLETED
                        }
                        if (attempt >= MAX_ATTEMPTS) throw IOException("HTTP 416：服务器拒绝续传请求")
                        if (resetToZero(taskId, tempFile, -1L, null) == null) return staleOutcome(taskId)
                        current = dao.getById(taskId) ?: return Outcome.SKIPPED
                        continue
                    }

                    code in 200..299 -> throw IOException("不支持的响应状态: HTTP $code")

                    else -> throw IOException("HTTP $code ${response.message}".trim())
                }
            } catch (e: IOException) {
                // 若协程已被取消（取消 / 暂停兜底 / 约束变化），转换为 CancellationException 交给 doWork 统一处理
                coroutineContext.ensureActive()
                val latest = dao.getById(taskId) ?: return Outcome.SKIPPED
                return when (latest.status) {
                    DownloadStatus.CANCELLED -> {
                        cleanupAfterCancel(latest)
                        Outcome.CANCELLED
                    }
                    DownloadStatus.PAUSED -> {
                        // 暂停兜底路径已经写了 PAUSED 并中断了 Call
                        finalizePaused(taskId, reliableDownloaded(latest), latest.totalBytes)
                        Outcome.PAUSED
                    }
                    DownloadStatus.DOWNLOADING -> {
                        handleFailure(taskId, latest, e)
                        Outcome.FAILED
                    }
                    else -> Outcome.SKIPPED
                }
            } finally {
                control.unregisterCall(taskId, call)
                closeQuietly(response)
            }
        }
    }

    /**
     * 流式读取响应体并写入临时文件：固定 64KB 缓冲区循环 read/write，内存占用恒定，支持任意大文件。
     *
     * @param append     true = 追加写（206 续传）；false = 覆盖写（200 重新下载，FileOutputStream 会截断旧内容）
     * @param startOffset 本次写入前临时文件已有的字节数
     * @param totalBytes  已知的文件总大小，-1 表示未知
     */
    private suspend fun consumeBody(
        taskId: Long,
        task: DownloadEntity,
        response: Response,
        tempFile: File,
        append: Boolean,
        startOffset: Long,
        totalBytes: Long,
        etag: String?
    ): StreamResult {
        val body = response.body ?: throw IOException("服务器返回了空响应体")
        var downloaded = startOffset
        var lastPersistAt = 0L
        var lastPersistedBytes = startOffset
        val buffer = ByteArray(BUFFER_SIZE)
        // 峰值速度采样：仅在节流落库点计算，避免额外高频写入
        var peakSpeed = 0L
        var lastSpeedRealtime = SystemClock.elapsedRealtime()
        var lastSpeedBytes = startOffset

        // 206 续传时，total / etag 可能刚刚从 Content-Range 才得知：立即写回（不改 downloadedBytes）
        if (append) {
            dao.updateMetaIfDownloading(taskId, totalBytes, etag, System.currentTimeMillis())
        }

        body.byteStream().use { input ->
            FileOutputStream(tempFile, append).use { output ->
                while (true) {
                    // 暂停请求：在缓冲区边界退出，use 块负责 flush + close，数据已完整落盘
                    if (control.isPauseRequested(taskId)) {
                        output.flush()
                        return StreamResult.PAUSED
                    }
                    coroutineContext.ensureActive()
                    val read = input.read(buffer)
                    if (read == -1) break
                    // 全局限速：写入前消费令牌
                    bandwidthLimiter.acquire(read.toLong())
                    output.write(buffer, 0, read)
                    downloaded += read

                    val now = System.currentTimeMillis()
                    val intervalReached = lastPersistAt == 0L || now - lastPersistAt >= PROGRESS_INTERVAL_MS
                    val bytesReached = downloaded - lastPersistedBytes >= PROGRESS_BYTES_INTERVAL
                    if (intervalReached || bytesReached) {
                        output.flush()
                        lastPersistAt = now
                        lastPersistedBytes = downloaded
                        // 动态刷新限速设置（用户修改后即时生效）
                        bandwidthLimiter.setRate(settingsStore.settings().maxDownloadSpeedBytesPerSecond)
                        // 未知大小时：定期检查剩余空间，避免磁盘耗尽后才发现
                        if (totalBytes <= 0L &&
                            !diskSpaceChecker.hasEnough(tempFile.parentFile, DiskSpaceChecker.MIN_RESERVE_BYTES)
                        ) {
                            throw DiskSpaceException(diskSpaceChecker.availableBytes(tempFile.parentFile))
                        }
                        // 采样瞬时速度并更新本次运行峰值
                        val realtime = SystemClock.elapsedRealtime()
                        val speedElapsed = realtime - lastSpeedRealtime
                        if (speedElapsed > 0L) {
                            val instant = (downloaded - lastSpeedBytes) * 1000L / speedElapsed
                            if (instant > peakSpeed) peakSpeed = instant
                            lastSpeedRealtime = realtime
                            lastSpeedBytes = downloaded
                        }
                        dao.updateProgressIfDownloading(
                            taskId, downloaded, totalBytes, progressOf(downloaded, totalBytes), peakSpeed, now
                        )
                    }
                }
                output.flush()
            }
        }

        val actualSize = tempFile.length()
        if (totalBytes > 0L && actualSize < totalBytes) {
            // 流提前结束（服务器断开连接 / 响应被截断）：保留已写入的数据，按失败处理，重试时可续传
            throw IOException("连接中断：已下载 $actualSize / $totalBytes 字节")
        }
        finalizeCompleted(taskId, task, tempFile, actualSize, if (totalBytes > 0L) totalBytes else actualSize)
        return StreamResult.COMPLETED
    }

    private suspend fun handleStreamEnd(
        taskId: Long,
        task: DownloadEntity,
        tempFile: File,
        result: StreamResult,
        total: Long
    ): Outcome = when (result) {
        StreamResult.COMPLETED -> Outcome.COMPLETED
        StreamResult.PAUSED -> {
            val length = tempFile.length()
            if (total > 0L && length >= total) {
                // 恰好下完但被暂停：按完成收尾（文件已完整）
                finalizeCompleted(taskId, task, tempFile, length, total)
                Outcome.COMPLETED
            } else {
                finalizePaused(taskId, length, total)
                Outcome.PAUSED
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 终态落库
    // ---------------------------------------------------------------------------------------------

    /** 下载完整：交付临时文件到最终位置（公共目录 / SAF 目录），再写数据库。返回时流已关闭、文件已落盘 */
    private suspend fun finalizeCompleted(
        taskId: Long,
        task: DownloadEntity,
        tempFile: File,
        downloaded: Long,
        total: Long,
        checksumSha256: String? = null
    ) {
        val finalSize = tempFile.length()
        val effectiveTotal = if (total > 0L) total else finalSize
        // 哈希在交付前基于临时文件计算（SAF 最终文件无法直接用 File 读取）
        val hash = checksumSha256 ?: Sha256.computeHex(tempFile)

        // 交付到最终存储位置（公共目录 / SAF 目录）；失败时保留临时文件并标记失败，不错误标记 COMPLETED
        val delivery = try {
            storageManager.deliver(tempFile, task.fileName, task.mimeType, task.storageType)
        } catch (t: Throwable) {
            handleFailure(taskId, task, t)
            return
        }
        deleteQuietly(tempFile)

        val (finalName, filePath, finalUri, storageType) = when (delivery) {
            is DeliveryResult.Public -> Quad(
                delivery.file.name,
                delivery.file.absolutePath,
                null,
                StorageType.PUBLIC
            )
            is DeliveryResult.Saf -> Quad(
                delivery.name,
                "${storageManager.displayName()}/${delivery.name}",
                delivery.uri.toString(),
                StorageType.SAF
            )
        }

        val updated = dao.markCompleted(
            id = taskId,
            fileName = finalName,
            filePath = filePath,
            finalUri = finalUri,
            storageType = storageType,
            mimeType = task.mimeType,
            downloadedBytes = finalSize,
            totalBytes = effectiveTotal,
            checksumSha256 = hash,
            now = System.currentTimeMillis()
        )
        dao.clearActiveConnections(taskId)
        if (updated == 0) {
            // 任务在收尾的时间窗内被取消 / 删除：回滚最终文件，保持"取消即无残留"的语义
            val latest = dao.getById(taskId)
            if (latest == null || latest.status == DownloadStatus.CANCELLED) {
                when (delivery) {
                    is DeliveryResult.Public -> deleteQuietly(delivery.file)
                    is DeliveryResult.Saf -> runCatching {
                        appContext.contentResolver.delete(delivery.uri, null, null)
                    }
                }
            }
        } else {
            // 真正完成：计入下载统计
            statsStore.onTaskCompleted(finalSize, task.fileName)
        }
    }

    /** 暂停落库：写入真实字节数 → 清暂停标记 → 通知 Repository 暂停完成（顺序不可颠倒） */
    private suspend fun finalizePaused(taskId: Long, downloaded: Long, total: Long) {
        dao.markPaused(taskId, downloaded, progressOf(downloaded, total), System.currentTimeMillis())
        dao.clearActiveConnections(taskId)
        control.clearPause(taskId)
        control.notifyPaused(taskId)
    }

    private suspend fun handleFailure(taskId: Long, task: DownloadEntity, error: Throwable) {
        val length = reliableDownloaded(task)
        dao.markFailedIfDownloading(
            id = taskId,
            downloadedBytes = length,
            progress = progressOf(length, task.totalBytes),
            errorMessage = describeError(error),
            now = System.currentTimeMillis()
        )
        dao.clearActiveConnections(taskId)
        statsStore.onTaskFailed()
    }

    /**
     * 服务器不支持 Range / 返回了不可信的 206 / 需要重新下载时：
     * 先删除本地临时文件，再把数据库进度清零。若此时任务已不再处于 DOWNLOADING（被取消/暂停），返回 null。
     */
    private suspend fun resetToZero(taskId: Long, tempFile: File, total: Long, etag: String?): DownloadEntity? {
        deleteQuietly(tempFile)
        val updated = dao.resetForRestart(taskId, total, etag, System.currentTimeMillis())
        val latest = dao.getById(taskId) ?: return null
        return if (updated > 0 && latest.status == DownloadStatus.DOWNLOADING) latest else null
    }

    /** 任务已不在 DOWNLOADING 时，给出对应的结局（并完成必要的清理 / 暂停确认） */
    private suspend fun staleOutcome(taskId: Long): Outcome {
        val latest = dao.getById(taskId) ?: return Outcome.SKIPPED
        return when (latest.status) {
            DownloadStatus.CANCELLED -> {
                cleanupAfterCancel(latest)
                Outcome.CANCELLED
            }
            DownloadStatus.PAUSED -> {
                finalizePaused(taskId, reliableDownloaded(latest), latest.totalBytes)
                Outcome.PAUSED
            }
            else -> Outcome.SKIPPED
        }
    }

    private suspend fun cleanupAfterCancel(task: DownloadEntity) {
        deleteQuietly(File(task.tempFilePath))
        control.clearPause(task.id)
    }

    // ---------------------------------------------------------------------------------------------
    // 取消 / 兜底异常处理
    // ---------------------------------------------------------------------------------------------

    /**
     * CoroutineWorker 被 WorkManager 取消时调用（NonCancellable 上下文中执行）。
     * - 状态是 CANCELLED：用户取消（或删除），清理临时文件并释放槽位；
     * - 状态仍是 DOWNLOADING：是 WorkManager 因约束不满足（如断网）等原因停止了本次执行，
     *   此时保留临时文件与 DOWNLOADING 状态，WorkManager 会在条件满足后重新运行本 Worker 并续传。
     */
    private suspend fun handleCancellation(taskId: Long) {
        val latest = dao.getById(taskId) ?: return
        if (latest.status == DownloadStatus.CANCELLED) {
            deleteQuietly(File(latest.tempFilePath))
            control.clearPause(taskId)
            queue.promoteQueued()
        }
    }

    private suspend fun handleUnexpectedFailure(taskId: Long, error: Throwable) {
        val task = dao.getById(taskId)
        if (task != null && task.status == DownloadStatus.DOWNLOADING) {
            handleFailure(taskId, task, error)
        }
        queue.promoteQueued()
    }

    // ---------------------------------------------------------------------------------------------
    // 工具
    // ---------------------------------------------------------------------------------------------

    private fun tempLength(task: DownloadEntity): Long {
        val file = File(task.tempFilePath)
        return if (file.exists()) file.length() else 0L
    }

    /**
     * 可靠的已下载字节数。
     * 多连接引擎会预分配临时文件，文件长度不能反映真实进度，因此改用 Chunk 已落盘字节之和；
     * 单连接路径未预分配，临时文件长度即真实进度。
     */
    private suspend fun reliableDownloaded(task: DownloadEntity): Long =
        if (task.engineMode == EngineMode.MULTI_RANGE) {
            chunkDao.sumDownloadedBytes(task.id) ?: 0L
        } else {
            tempLength(task)
        }

    private fun describeError(error: Throwable): String = when (error) {
        is DiskSpaceException -> error.message ?: "磁盘空间不足"
        is SocketTimeoutException -> "连接超时，请检查网络后重试"
        is UnknownHostException -> "无法解析服务器地址，请检查网络"
        is ConnectException -> "无法连接服务器"
        is SSLException -> "建立安全连接失败"
        else -> {
            if (DiskSpaceChecker.isDiskFull(error)) "磁盘空间不足，请清理存储空间后重试"
            else error.message?.takeIf { it.isNotBlank() } ?: "下载失败（${error.javaClass.simpleName}）"
        }
    }

    private fun closeQuietly(response: Response?) {
        runCatching { response?.close() }
    }

    private fun deleteQuietly(file: File) {
        runCatching { if (file.exists()) file.delete() }
    }

    private enum class Outcome { COMPLETED, PAUSED, FAILED, CANCELLED, SKIPPED }

    private enum class StreamResult { COMPLETED, PAUSED }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    companion object {
        const val KEY_TASK_ID = "task_id"

        /** 读缓冲区 64KB：内存占用恒定，与文件大小无关 */
        private const val BUFFER_SIZE = 64 * 1024

        /** 进度写库节流：至少间隔 400ms 或至少新增 256KB 才写一次数据库 */
        private const val PROGRESS_INTERVAL_MS = 400L
        private const val PROGRESS_BYTES_INTERVAL = 256L * 1024

        /** 单次执行内最多发起的请求轮数（用于 206 校验失败 / 416 后重新从头下载） */
        private const val MAX_ATTEMPTS = 2

        /** HTTP 416 Range Not Satisfiable */
        private const val HTTP_RANGE_NOT_SATISFIABLE = 416

        fun progressOf(downloaded: Long, total: Long): Int =
            if (total > 0L) ((downloaded * 100) / total).toInt().coerceIn(0, 100) else 0
    }
}
