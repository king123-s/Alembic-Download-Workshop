package com.example.downloadmanager.ui.detail

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.downloadmanager.data.database.DownloadChunkEntity
import com.example.downloadmanager.data.database.DownloadSegmentEntity
import com.example.downloadmanager.data.database.SegmentChunkDao
import com.example.downloadmanager.data.stats.StatsStore
import com.example.downloadmanager.domain.model.ChunkStatus
import com.example.downloadmanager.domain.model.DownloadStatus
import com.example.downloadmanager.domain.model.DownloadTask
import com.example.downloadmanager.domain.model.EngineMode
import com.example.downloadmanager.domain.model.TaskPriority
import com.example.downloadmanager.domain.repository.DownloadRepository
import com.example.downloadmanager.ui.common.ChunkRenderState
import com.example.downloadmanager.ui.common.UiEvent
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Segment 聚合展示数据 */
data class SegmentUi(
    val index: Int,
    val startByte: Long,
    val endExclusive: Long,
    val downloadedBytes: Long,
    val completedChunks: Int,
    val totalChunks: Int,
    val percent: Int
)

data class DetailUiState(
    val task: DownloadTask? = null,
    val speedBps: Long = 0L,
    val averageBps: Long = 0L,
    val history: List<Float> = emptyList(),
    val chunks: List<ChunkRenderState> = emptyList(),
    val segments: List<SegmentUi> = emptyList()
) {
    val isMultiRange: Boolean get() = task?.engineMode == EngineMode.MULTI_RANGE && chunks.isNotEmpty()
}

/**
 * 下载详情 ViewModel：观察单个任务的真实状态，计算实时速度、平均速度、速度历史曲线，
 * 以及多连接引擎下的 Chunk 覆盖图与 Segment 聚合进度。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DownloadDetailViewModel @Inject constructor(
    private val repository: DownloadRepository,
    private val statsStore: StatsStore,
    private val chunkDao: SegmentChunkDao
) : ViewModel() {

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<UiEvent> = _events

    private val taskIdFlow = MutableStateFlow<Long?>(null)

    // 速度采样状态
    private var prevBytes = -1L
    private var prevTimeMs = 0L
    private var lastSpeed = 0L
    private var accBytes = 0L
    private var accTimeMs = 0L
    private val history = ArrayDeque<Float>()

    private val chunksFlow = taskIdFlow.flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else chunkDao.observeChunks(id)
    }
    private val segmentsFlow = taskIdFlow.flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else chunkDao.observeSegments(id)
    }

    val uiState: StateFlow<DetailUiState> = combine(
        repository.observeTasks(),
        taskIdFlow,
        chunksFlow,
        segmentsFlow
    ) { tasks, id, chunks, segments ->
        val task = id?.let { tid -> tasks.firstOrNull { it.id == tid } }
        buildState(task, chunks, segments)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailUiState())

    fun start(taskId: Long) {
        taskIdFlow.value = taskId
    }

    fun pause() = runAction("暂停失败") { repository.pause(id()) }
    fun resume() = runAction("继续失败") { repository.resume(id()) }
    fun cancel() = runAction("取消失败") { repository.cancel(id()) }
    fun retry() = runAction("重试失败") { repository.retry(id()) }
    fun delete() = runAction("删除失败") {
        repository.delete(id(), deleteFiles = true)
        _events.tryEmit(UiEvent.ShowMessage("已删除"))
    }

    fun setPriority(priority: TaskPriority) = runAction("设置优先级失败") { repository.setPriority(id(), priority) }
    fun immediateDownload() = runAction("立即下载失败") { repository.immediateDownload(id()) }

    private suspend fun id(): Long = taskIdFlow.value ?: 0L

    private fun runAction(prefix: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _events.tryEmit(UiEvent.ShowMessage("$prefix：${t.message ?: "未知错误"}"))
            }
        }
    }

    private fun buildState(
        task: DownloadTask?,
        chunks: List<DownloadChunkEntity>,
        segments: List<DownloadSegmentEntity>
    ): DetailUiState {
        if (task == null) return DetailUiState()
        val speed = sampleSpeed(task)

        val segIndexById = segments.associate { it.id to it.segmentIndex }
        val renderChunks = chunks.map { c ->
            ChunkRenderState(
                startByte = c.startByte,
                endExclusive = c.endExclusive,
                downloadedBytes = c.downloadedBytes,
                status = c.status,
                segmentIndex = segIndexById[c.segmentId] ?: 0
            )
        }
        val segmentUi = segments.map { seg ->
            val segChunks = chunks.filter { it.segmentId == seg.id }
            val downloaded = segChunks.sumOf { it.downloadedBytes }
            val completed = segChunks.count { it.status == ChunkStatus.COMPLETED }
            val length = (seg.endExclusive - seg.startByte).coerceAtLeast(1L)
            SegmentUi(
                index = seg.segmentIndex,
                startByte = seg.startByte,
                endExclusive = seg.endExclusive,
                downloadedBytes = downloaded,
                completedChunks = completed,
                totalChunks = segChunks.size,
                percent = ((downloaded * 100) / length).toInt().coerceIn(0, 100)
            )
        }

        return DetailUiState(
            task = task,
            speedBps = speed,
            averageBps = avg(),
            history = history.toList(),
            chunks = renderChunks,
            segments = segmentUi
        )
    }

    private fun sampleSpeed(task: DownloadTask): Long {
        val now = SystemClock.elapsedRealtime()
        var speed = 0L
        if (task.status == DownloadStatus.DOWNLOADING) {
            if (prevBytes >= 0L && prevTimeMs > 0L) {
                val elapsed = now - prevTimeMs
                val delta = task.downloadedBytes - prevBytes
                if (delta < 0L) {
                    accBytes = 0L
                    accTimeMs = 0L
                    lastSpeed = 0L
                } else if (elapsed >= MIN_SAMPLE_INTERVAL_MS && delta > 0L) {
                    val instant = delta * 1000L / elapsed
                    speed = if (lastSpeed > 0L) (lastSpeed + instant) / 2 else instant
                    lastSpeed = speed
                    accBytes += delta
                    accTimeMs += elapsed
                    statsStore.recordSpeed(speed, elapsed)
                } else {
                    speed = lastSpeed
                }
            }
            prevBytes = task.downloadedBytes
            prevTimeMs = now
            if (speed > 0L) {
                history.addLast(speed.toFloat())
                if (history.size > HISTORY_MAX) history.removeFirst()
            }
        } else {
            prevBytes = -1L
            prevTimeMs = 0L
            lastSpeed = 0L
        }
        return speed
    }

    private fun avg(): Long = if (accTimeMs > 0L) accBytes * 1000L / accTimeMs else 0L

    companion object {
        private const val MIN_SAMPLE_INTERVAL_MS = 250L
        private const val HISTORY_MAX = 90
    }
}
