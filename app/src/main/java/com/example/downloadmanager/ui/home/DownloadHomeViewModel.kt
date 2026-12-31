package com.example.downloadmanager.ui.home

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.downloadmanager.data.stats.StatsStore
import com.example.downloadmanager.domain.model.DownloadStatus
import com.example.downloadmanager.domain.model.DownloadTask
import com.example.downloadmanager.domain.model.TaskPriority
import com.example.downloadmanager.domain.repository.DownloadRepository
import com.example.downloadmanager.ui.common.DownloadAction
import com.example.downloadmanager.ui.common.DownloadCategory
import com.example.downloadmanager.ui.common.DownloadItem
import com.example.downloadmanager.ui.common.SortOrder
import com.example.downloadmanager.ui.common.TaskUi
import com.example.downloadmanager.ui.common.UiEvent
import com.example.downloadmanager.ui.common.canPause
import com.example.downloadmanager.ui.common.canResume
import com.example.downloadmanager.ui.common.canRetry
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 主页列表状态 */
data class HomeUiState(
    val items: List<DownloadItem> = emptyList(),
    val isLoaded: Boolean = false,
    val totalSpeedBps: Long = 0L,
    val downloadingCount: Int = 0,
    val hasRunning: Boolean = false,
    val category: DownloadCategory = DownloadCategory.ALL,
    val sortOrder: SortOrder = SortOrder.NEWEST_FIRST,
    val categoryCounts: Map<DownloadCategory, Int> = emptyMap(),
    val selectionMode: Boolean = false,
    val selectedIds: Set<Long> = emptySet(),
    val query: String = "",
    val searchExpanded: Boolean = false
)

/**
 * 下载主页 ViewModel。
 * 只观察 Room 真实任务流，叠加 搜索/分类/排序/多选 四个 UI 状态，派生出列表、总速度、数量统计。
 */
@HiltViewModel
class DownloadHomeViewModel @Inject constructor(
    private val repository: DownloadRepository,
    private val statsStore: StatsStore
) : ViewModel() {

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<UiEvent> = _events

    private val category = MutableStateFlow(DownloadCategory.ALL)
    private val sortOrder = MutableStateFlow(SortOrder.NEWEST_FIRST)
    private val search = MutableStateFlow(SearchState())
    private val selection = MutableStateFlow(SelectionState())

    private val samples = mutableMapOf<Long, SpeedSample>()
    private var lastEmitMs = 0L

    val uiState: StateFlow<HomeUiState> = combine(
        repository.observeTasks(),
        category,
        sortOrder,
        search,
        selection
    ) { tasks, cat, sort, searchState, sel ->
        buildState(tasks, cat, sort, searchState, sel)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    init {
        viewModelScope.launch { runCatching { repository.reconcile() } }
    }

    // ---------------------------------------------------------------------------------------------
    // 筛选 / 排序 / 搜索 / 多选
    // ---------------------------------------------------------------------------------------------

    fun setCategory(value: DownloadCategory) { category.value = value }
    fun setSortOrder(value: SortOrder) { sortOrder.value = value }
    fun setQuery(value: String) { search.value = search.value.copy(query = value) }
    fun setSearchExpanded(value: Boolean) { search.value = search.value.copy(expanded = value) }

    fun startSelection(id: Long) {
        selection.value = SelectionState(mode = true, ids = setOf(id))
    }

    fun toggleSelection(id: Long) {
        val sel = selection.value
        if (!sel.mode) return
        val ids = if (id in sel.ids) sel.ids - id else sel.ids + id
        if (ids.isEmpty()) {
            selection.value = SelectionState()
        } else {
            selection.value = sel.copy(ids = ids)
        }
    }

    fun selectAllVisible(items: List<DownloadItem>) {
        selection.value = SelectionState(mode = true, ids = items.map { it.id }.toSet())
    }

    /** 全选 / 取消全选：当可见项已全部选中时切换为清空选择，否则全选可见项 */
    fun toggleSelectAll(items: List<DownloadItem>) {
        val visibleIds = items.map { it.id }.toSet()
        val alreadyAll = visibleIds.isNotEmpty() && visibleIds.all { it in selection.value.ids }
        if (alreadyAll) {
            clearSelection()
        } else {
            selection.value = SelectionState(mode = true, ids = visibleIds)
        }
    }

    fun clearSelection() {
        selection.value = SelectionState(mode = true, ids = emptySet())
    }

    fun exitSelection() { selection.value = SelectionState() }

    // ---------------------------------------------------------------------------------------------
    // 动作
    // ---------------------------------------------------------------------------------------------

    fun onAction(action: DownloadAction, taskId: Long) = runAction(prefixOf(action)) {
        when (action) {
            DownloadAction.PAUSE -> repository.pause(taskId)
            DownloadAction.RESUME -> repository.resume(taskId)
            DownloadAction.CANCEL -> repository.cancel(taskId)
            DownloadAction.RETRY -> repository.retry(taskId)
            DownloadAction.DELETE_TASK -> repository.delete(taskId, deleteFiles = false)
            DownloadAction.DELETE_TASK_AND_FILE -> repository.delete(taskId, deleteFiles = true)
        }
    }

    fun pauseAll() = runAction("暂停全部失败") { repository.pauseAll() }
    fun resumeAll() = runAction("继续全部失败") { repository.resumeAll() }

    /** 批量操作：暂停 / 继续 / 重试 / 删除（按各自状态过滤），返回成功/失败数量并反馈 */
    fun batchAction(action: DownloadAction, items: List<DownloadItem>) {
        val ids = selection.value.ids
        if (ids.isEmpty()) return
        val targets = items.filter { it.id in ids }
        val eligible = when (action) {
            DownloadAction.PAUSE -> targets.filter { it.canPause() }
            DownloadAction.RESUME -> targets.filter { it.canResume() }
            DownloadAction.RETRY -> targets.filter { it.canRetry() }
            DownloadAction.DELETE_TASK, DownloadAction.DELETE_TASK_AND_FILE -> targets
            else -> emptyList()
        }
        runAction(prefixOf(action)) {
            var success = 0
            var failed = 0
            for (item in eligible) {
                try {
                    when (action) {
                        DownloadAction.PAUSE -> repository.pause(item.id)
                        DownloadAction.RESUME -> repository.resume(item.id)
                        DownloadAction.RETRY -> repository.retry(item.id)
                        DownloadAction.DELETE_TASK -> repository.delete(item.id, deleteFiles = false)
                        DownloadAction.DELETE_TASK_AND_FILE -> repository.delete(item.id, deleteFiles = true)
                        else -> Unit
                    }
                    success++
                } catch (_: Throwable) {
                    failed++
                }
            }
            _events.tryEmit(UiEvent.ShowMessage(getStringBatchResult(action, success, failed)))
        }
        exitSelection()
    }

    private fun getStringBatchResult(action: DownloadAction, success: Int, failed: Int): String {
        val verb = when (action) {
            DownloadAction.PAUSE -> "暂停"
            DownloadAction.RESUME -> "继续"
            DownloadAction.RETRY -> "重试"
            DownloadAction.DELETE_TASK, DownloadAction.DELETE_TASK_AND_FILE -> "删除"
            else -> "操作"
        }
        return if (failed == 0) "${verb}完成：成功 $success 项" else "${verb}：成功 $success 项，失败 $failed 项"
    }

    private fun prefixOf(action: DownloadAction): String = when (action) {
        DownloadAction.PAUSE -> "暂停失败"
        DownloadAction.RESUME -> "继续失败"
        DownloadAction.CANCEL -> "取消失败"
        DownloadAction.RETRY -> "重试失败"
        DownloadAction.DELETE_TASK, DownloadAction.DELETE_TASK_AND_FILE -> "删除失败"
    }

    private fun runAction(errorPrefix: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _events.tryEmit(UiEvent.ShowMessage("$errorPrefix：${t.message ?: "未知错误"}"))
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 状态构建
    // ---------------------------------------------------------------------------------------------

    private fun buildState(
        tasks: List<DownloadTask>,
        cat: DownloadCategory,
        sort: SortOrder,
        searchState: SearchState,
        sel: SelectionState
    ): HomeUiState {
        val now = SystemClock.elapsedRealtime()
        val aliveIds = tasks.mapTo(HashSet()) { it.id }
        samples.keys.retainAll(aliveIds)

        // 对所有任务更新速度采样，保证切回分类时速度依然连续
        val allItems = tasks.map { task ->
            val speed = updateSample(task, now)
            task.toItem(speed)
        }

        val queryLower = searchState.query.trim().lowercase()
        val filtered = allItems.filter { item ->
            TaskUi.matches(cat, item.status) &&
                (queryLower.isEmpty() || item.fileName.lowercase().contains(queryLower))
        }
        val sorted = sortItems(filtered, sort)

        val totalSpeed = allItems.filter { it.status == DownloadStatus.DOWNLOADING }.sumOf { it.speedBytesPerSec }
        recordTotalSpeed(totalSpeed, now)

        val downloadingCount = allItems.count { it.status == DownloadStatus.DOWNLOADING }
        val hasRunning = tasks.any {
            it.status == DownloadStatus.DOWNLOADING ||
                it.status == DownloadStatus.QUEUED ||
                it.status == DownloadStatus.PENDING
        }
        // 分类计数与 TaskUi.matches 使用同一条件，保证 Tab 数字与列表内容一致
        val activeStatuses = setOf(
            DownloadStatus.PENDING,
            DownloadStatus.QUEUED,
            DownloadStatus.DOWNLOADING
        )
        val counts = mapOf(
            DownloadCategory.ALL to tasks.size,
            DownloadCategory.DOWNLOADING to tasks.count { it.status in activeStatuses },
            DownloadCategory.PAUSED to tasks.count { it.status == DownloadStatus.PAUSED },
            DownloadCategory.COMPLETED to tasks.count { it.status == DownloadStatus.COMPLETED },
            DownloadCategory.FAILED to tasks.count { it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED }
        )

        return HomeUiState(
            items = sorted,
            isLoaded = true,
            totalSpeedBps = totalSpeed,
            downloadingCount = downloadingCount,
            hasRunning = hasRunning,
            category = cat,
            sortOrder = sort,
            categoryCounts = counts,
            selectionMode = sel.mode,
            selectedIds = sel.ids,
            query = searchState.query,
            searchExpanded = searchState.expanded
        )
    }

    private fun sortItems(items: List<DownloadItem>, sort: SortOrder): List<DownloadItem> {
        // 所有排序都带 id 次级键，保证结果稳定，不会因 Flow 更新而频繁跳动
        return when (sort) {
            SortOrder.NEWEST_FIRST ->
                items.sortedWith(compareByDescending<DownloadItem> { it.createdAt }.thenByDescending { it.id })
            SortOrder.OLDEST_FIRST ->
                items.sortedWith(compareBy<DownloadItem> { it.createdAt }.thenBy { it.id })
            SortOrder.NAME_ASC ->
                items.sortedWith(compareBy<DownloadItem> { it.fileName.lowercase() }.thenBy { it.id })
            SortOrder.NAME_DESC ->
                items.sortedWith(compareByDescending<DownloadItem> { it.fileName.lowercase() }.thenBy { it.id })
            SortOrder.SIZE_DESC ->
                items.sortedWith(compareByDescending<DownloadItem> { it.sortSize }.thenByDescending { it.id })
            SortOrder.SIZE_ASC ->
                items.sortedWith(compareBy<DownloadItem> { it.sortSize }.thenBy { it.id })
            SortOrder.PRIORITY ->
                items.sortedWith(compareBy<DownloadItem> { it.priority.sortRank() }.thenByDescending { it.createdAt }.thenByDescending { it.id })
            SortOrder.PROGRESS_DESC ->
                items.sortedWith(compareByDescending<DownloadItem> { it.progress }.thenByDescending { it.id })
        }
    }

    private fun updateSample(task: DownloadTask, now: Long): Long {
        val prev = samples[task.id]
        if (task.status != DownloadStatus.DOWNLOADING) {
            samples[task.id] = SpeedSample(task.downloadedBytes, now, 0L)
            return 0L
        }
        if (prev == null || task.downloadedBytes < prev.bytes) {
            samples[task.id] = SpeedSample(task.downloadedBytes, now, 0L)
            return 0L
        }
        val elapsed = now - prev.timeMs
        if (elapsed < MIN_SAMPLE_INTERVAL_MS) return prev.speedBps
        val instant = (task.downloadedBytes - prev.bytes) * 1000L / elapsed
        val smoothed = if (prev.speedBps > 0L && instant > 0L) (prev.speedBps + instant) / 2 else instant
        samples[task.id] = SpeedSample(task.downloadedBytes, now, smoothed)
        return smoothed
    }

    private fun recordTotalSpeed(totalSpeed: Long, now: Long) {
        val elapsed = if (lastEmitMs == 0L) 0L else now - lastEmitMs
        lastEmitMs = now
        if (totalSpeed > 0L && elapsed > 0L) {
            statsStore.recordSpeed(totalSpeed, elapsed)
        }
    }

    private data class SpeedSample(val bytes: Long, val timeMs: Long, val speedBps: Long)
    private data class SelectionState(val mode: Boolean = false, val ids: Set<Long> = emptySet())
    private data class SearchState(val query: String = "", val expanded: Boolean = false)

    companion object {
        private const val MIN_SAMPLE_INTERVAL_MS = 250L
    }
}

private fun TaskPriority.sortRank(): Int = when (this) {
    TaskPriority.HIGH -> 0
    TaskPriority.NORMAL -> 1
    TaskPriority.LOW -> 2
}

private fun DownloadTask.toItem(speed: Long): DownloadItem = DownloadItem(
    id = id,
    fileName = fileName,
    url = url,
    filePath = filePath,
    status = status,
    progress = progress.coerceIn(0, 100),
    downloadedBytes = downloadedBytes,
    totalBytes = totalBytes,
    speedBytesPerSec = speed,
    errorMessage = errorMessage,
    priority = priority,
    createdAt = createdAt,
    completedAt = completedAt
)
