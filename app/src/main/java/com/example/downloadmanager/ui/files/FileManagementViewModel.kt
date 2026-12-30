package com.example.downloadmanager.ui.files

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.downloadmanager.data.file.FileManager
import com.example.downloadmanager.domain.model.FileEntry
import com.example.downloadmanager.ui.common.FileType
import com.example.downloadmanager.ui.common.TaskUi
import com.example.downloadmanager.ui.common.UiEvent
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 文件分类（与下载列表的文件类型图标一致，扩展为文件管理分类） */
enum class FileCategory { ALL, IMAGE, VIDEO, AUDIO, DOCUMENT, ARCHIVE, OTHER }

enum class FileSort { NAME_ASC, NAME_DESC, SIZE_DESC, SIZE_ASC, DATE_DESC, DATE_ASC }

data class FileUiState(
    val files: List<FileEntry> = emptyList(),
    val category: FileCategory = FileCategory.ALL,
    val sort: FileSort = FileSort.DATE_DESC,
    val query: String = "",
    val loading: Boolean = false,
    val error: String? = null
) {
    val filtered: List<FileEntry> get() {
        val q = query.trim().lowercase()
        return files
            .filter { f -> matchesCategory(f, category) }
            .filter { f -> q.isEmpty() || f.name.lowercase().contains(q) }
            .let { sortFiles(it, sort) }
    }
}

@HiltViewModel
class FileManagementViewModel @Inject constructor(
    private val fileManager: FileManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(FileUiState())
    val uiState: StateFlow<FileUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(loading = true, error = null)
            try {
                val files = fileManager.listFiles()
                _uiState.value = _uiState.value.copy(files = files, loading = false)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _uiState.value = _uiState.value.copy(loading = false, error = t.message ?: "扫描失败")
            }
        }
    }

    fun setCategory(c: FileCategory) { _uiState.value = _uiState.value.copy(category = c) }
    fun setSort(s: FileSort) { _uiState.value = _uiState.value.copy(sort = s) }
    fun setQuery(q: String) { _uiState.value = _uiState.value.copy(query = q) }

    fun delete(entry: FileEntry) {
        viewModelScope.launch {
            try {
                if (fileManager.delete(entry)) {
                    _uiState.value = _uiState.value.copy(files = _uiState.value.files.filterNot { it.key == entry.key })
                    _events.tryEmit(UiEvent.ShowMessage("已删除"))
                } else {
                    _events.tryEmit(UiEvent.ShowMessage("删除失败"))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _events.tryEmit(UiEvent.ShowMessage("删除失败：${t.message}"))
            }
        }
    }

    fun rename(entry: FileEntry, newName: String) {
        viewModelScope.launch {
            try {
                val renamed = fileManager.rename(entry, newName)
                if (renamed != null) {
                    _uiState.value = _uiState.value.copy(
                        files = _uiState.value.files.map { if (it.key == entry.key) renamed else it }
                    )
                    _events.tryEmit(UiEvent.ShowMessage("已重命名"))
                } else {
                    _events.tryEmit(UiEvent.ShowMessage("重命名失败（名称冲突或不可写）"))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _events.tryEmit(UiEvent.ShowMessage("重命名失败：${t.message}"))
            }
        }
    }
}

private fun matchesCategory(f: FileEntry, c: FileCategory): Boolean {
    if (c == FileCategory.ALL) return true
    return fileTypeOf(f) == when (c) {
        FileCategory.IMAGE -> FileType.IMAGE
        FileCategory.VIDEO -> FileType.VIDEO
        FileCategory.AUDIO -> FileType.AUDIO
        FileCategory.DOCUMENT -> FileType.DOCUMENT
        FileCategory.ARCHIVE -> FileType.ARCHIVE
        FileCategory.OTHER -> FileType.GENERIC
        FileCategory.ALL -> FileType.GENERIC
    }
}

private fun fileTypeOf(f: FileEntry): FileType =
    if (f.mimeType.isNullOrBlank()) TaskUi.fileTypeOf(f.name) else mimeToType(f.mimeType)

private fun mimeToType(mime: String): FileType = when {
    mime.startsWith("image/") -> FileType.IMAGE
    mime.startsWith("video/") -> FileType.VIDEO
    mime.startsWith("audio/") -> FileType.AUDIO
    mime.startsWith("text/") || mime.contains("pdf") || mime.contains("word") ||
        mime.contains("document") || mime.contains("sheet") || mime.contains("presentation") -> FileType.DOCUMENT
    mime.contains("zip") || mime.contains("compressed") || mime.contains("archive") ||
        mime.contains("tar") || mime.contains("rar") || mime.contains("7z") -> FileType.ARCHIVE
    else -> FileType.GENERIC
}

private fun sortFiles(files: List<FileEntry>, sort: FileSort): List<FileEntry> = when (sort) {
    FileSort.NAME_ASC -> files.sortedWith(compareBy<FileEntry> { it.name.lowercase() }.thenBy { it.key })
    FileSort.NAME_DESC -> files.sortedWith(compareByDescending<FileEntry> { it.name.lowercase() }.thenBy { it.key })
    FileSort.SIZE_DESC -> files.sortedWith(compareByDescending<FileEntry> { it.size }.thenBy { it.key })
    FileSort.SIZE_ASC -> files.sortedWith(compareBy<FileEntry> { it.size }.thenBy { it.key })
    FileSort.DATE_DESC -> files.sortedWith(compareByDescending<FileEntry> { it.lastModified }.thenBy { it.key })
    FileSort.DATE_ASC -> files.sortedWith(compareBy<FileEntry> { it.lastModified }.thenBy { it.key })
}
