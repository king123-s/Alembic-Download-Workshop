package com.example.downloadmanager.ui.add

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.downloadmanager.data.network.HttpProber
import com.example.downloadmanager.data.network.ProbeResult
import com.example.downloadmanager.domain.repository.CreateTaskResult
import com.example.downloadmanager.domain.repository.DownloadRepository
import com.example.downloadmanager.ui.common.UiEvent
import com.example.downloadmanager.util.FileNameUtils
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AddUiState(
    val probing: Boolean = false,
    val probeResult: ProbeResult? = null
)

/** 一次 AddDownloadBottomSheet 结束后的结果 */
sealed interface AddUiEvent {
    /** 任务创建成功（关闭弹窗） */
    data object Created : AddUiEvent
    data class Message(val text: String) : AddUiEvent
}

@HiltViewModel
class AddDownloadViewModel @Inject constructor(
    private val repository: DownloadRepository,
    private val prober: HttpProber
) : ViewModel() {

    private val _uiState = MutableStateFlow(AddUiState())
    val uiState: StateFlow<AddUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<AddUiEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<AddUiEvent> = _events.asSharedFlow()

    private var isAdding = false

    /** URL 失去焦点或点击「探测」时调用 */
    fun probe(url: String) {
        val trimmed = url.trim()
        if (trimmed.isEmpty() || (!trimmed.startsWith("http://") && !trimmed.startsWith("https://"))) return
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = _uiState.value.copy(probing = true)
            val result = try {
                prober.probe(trimmed)
            } catch (t: Throwable) {
                ProbeResult(-1L, false, null)
            }
            _uiState.value = AddUiState(probing = false, probeResult = result)
        }
    }

    fun inferredName(url: String): String = FileNameUtils.inferFromUrl(url)

    fun startDownload(url: String, fileName: String) {
        if (isAdding) return
        isAdding = true
        viewModelScope.launch {
            try {
                when (val result = repository.createTask(url.trim(), fileName.trim().ifEmpty { null })) {
                    is CreateTaskResult.Success -> _events.tryEmit(AddUiEvent.Created)
                    is CreateTaskResult.Invalid -> _events.tryEmit(AddUiEvent.Message(result.message))
                    is CreateTaskResult.Failed -> _events.tryEmit(AddUiEvent.Message("创建任务失败：${result.message}"))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _events.tryEmit(AddUiEvent.Message("创建任务失败：${t.message ?: "未知错误"}"))
            } finally {
                isAdding = false
            }
        }
    }
}