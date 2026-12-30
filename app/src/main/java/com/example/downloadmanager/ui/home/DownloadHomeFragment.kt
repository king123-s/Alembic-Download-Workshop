package com.example.downloadmanager.ui.home

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Parcelable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.MimeTypeMap
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.addCallback
import androidx.core.content.FileProvider
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.downloadmanager.R
import com.example.downloadmanager.data.engine.Sha256
import com.example.downloadmanager.databinding.FragmentDownloadHomeBinding
import com.example.downloadmanager.ui.add.AddDownloadBottomSheet
import com.example.downloadmanager.ui.common.DownloadAction
import com.example.downloadmanager.ui.confirm.DownloadConfirmDialog
import com.example.downloadmanager.ui.common.DownloadCategory
import com.example.downloadmanager.ui.common.DownloadItem
import com.example.downloadmanager.ui.common.PrimaryAction
import com.example.downloadmanager.ui.common.SortOrder
import com.example.downloadmanager.ui.common.UiEvent
import com.example.downloadmanager.ui.common.canOpen
import com.example.downloadmanager.ui.detail.DownloadDetailActivity
import com.example.downloadmanager.util.FileNameUtils
import com.example.downloadmanager.util.LinkCapture
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/**
 * 下载主页：搜索、分类筛选、排序、任务列表、总速度/数量统计、多选批量操作，以及单任务的更多菜单。
 */
@AndroidEntryPoint
class DownloadHomeFragment : Fragment() {

    private var _binding: FragmentDownloadHomeBinding? = null
    private val binding get() = _binding!!
    private val viewModel: DownloadHomeViewModel by viewModels()

    @Inject
    lateinit var linkCapture: LinkCapture

    private val adapter = DownloadAdapter(
        onClick = { item -> openDetail(item.id) },
        onLongClick = { item ->
            if (viewModel.uiState.value.selectionMode) {
                viewModel.toggleSelection(item.id)
            } else {
                viewModel.startSelection(item.id)
            }
        },
        onToggleSelection = { id -> viewModel.toggleSelection(id) },
        onPrimaryAction = { item -> onPrimaryAction(item) },
        onMore = { item, anchor -> showItemMenu(item, anchor) }
    )

    private lateinit var backCallback: OnBackPressedCallback

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentDownloadHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupList()
        setupChips()
        setupToolbar()
        setupSearch()
        setupActions()
        observe()

        // 恢复列表滚动位置
        savedInstanceState?.getParcelable<Parcelable>(KEY_LIST_STATE)?.let {
            binding.taskList.layoutManager?.onRestoreInstanceState(it)
        }

        backCallback = requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner) {
            if (viewModel.uiState.value.searchExpanded) {
                viewModel.setSearchExpanded(false)
            } else {
                viewModel.exitSelection()
            }
        }
        backCallback.isEnabled = false
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putParcelable(KEY_LIST_STATE, binding.taskList.layoutManager?.onSaveInstanceState())
    }

    private fun setupList() {
        binding.taskList.layoutManager = LinearLayoutManager(requireContext())
        binding.taskList.adapter = adapter
        binding.taskList.setHasFixedSize(false)
    }

    private fun setupChips() {
        binding.chipAll.setOnClickListener { viewModel.setCategory(DownloadCategory.ALL) }
        binding.chipDownloading.setOnClickListener { viewModel.setCategory(DownloadCategory.DOWNLOADING) }
        binding.chipCompleted.setOnClickListener { viewModel.setCategory(DownloadCategory.COMPLETED) }
        binding.chipPaused.setOnClickListener { viewModel.setCategory(DownloadCategory.PAUSED) }
        binding.chipFailed.setOnClickListener { viewModel.setCategory(DownloadCategory.FAILED) }
        binding.chipWaiting.setOnClickListener { viewModel.setCategory(DownloadCategory.WAITING) }
    }

    private fun setupToolbar() {
        binding.sortButton.setOnClickListener { showSortMenu() }
        binding.moreButton.setOnClickListener { showMoreMenu() }
    }

    private fun setupSearch() {
        binding.searchButton.setOnClickListener {
            val expanded = !viewModel.uiState.value.searchExpanded
            viewModel.setSearchExpanded(expanded)
            if (expanded) binding.searchInput.requestFocus()
        }
        binding.searchInput.doAfterTextChanged { editable ->
            viewModel.setQuery(editable?.toString().orEmpty())
        }
        binding.clearSearchButton.setOnClickListener {
            binding.searchInput.setText("")
            viewModel.setQuery("")
        }
        binding.searchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard(binding.searchInput)
                true
            } else {
                false
            }
        }
    }

    private fun showSortMenu() {
        val menu = PopupMenu(requireContext(), binding.sortButton)
        val options = listOf(
            SortOrder.NEWEST_FIRST to R.string.sort_newest,
            SortOrder.OLDEST_FIRST to R.string.sort_oldest,
            SortOrder.NAME_ASC to R.string.sort_name_asc,
            SortOrder.NAME_DESC to R.string.sort_name_desc,
            SortOrder.SIZE_DESC to R.string.sort_size_desc,
            SortOrder.SIZE_ASC to R.string.sort_size_asc,
            SortOrder.PRIORITY to R.string.sort_priority,
            SortOrder.PROGRESS_DESC to R.string.sort_progress_desc
        )
        options.forEachIndexed { index, (_, labelRes) ->
            menu.menu.add(0, index, index, getString(labelRes))
        }
        // 单选勾选组：打开时高亮当前排序规则，切换后及时更新
        menu.menu.setGroupCheckable(0, true, true)
        val currentIndex = options.indexOfFirst { it.first == viewModel.uiState.value.sortOrder }
        if (currentIndex >= 0) menu.menu.findItem(currentIndex).isChecked = true

        menu.setOnMenuItemClickListener { item ->
            val order = options[item.itemId].first
            viewModel.setSortOrder(order)
            menu.dismiss()
            true
        }
        menu.show()
    }

    private fun showMoreMenu() {
        val menu = PopupMenu(requireContext(), binding.moreButton)
        menu.menu.add(0, MENU_FILE_MANAGER, 0, getString(R.string.file_manager_entry))
        menu.menu.add(0, MENU_PAUSE_ALL, 1, getString(R.string.action_pause_all))
        menu.menu.add(0, MENU_RESUME_ALL, 2, getString(R.string.action_resume_all))
        menu.menu.add(0, MENU_SELECT_ALL, 3, getString(R.string.action_select_all))
        menu.menu.add(0, MENU_EXIT_SELECTION, 4, getString(R.string.action_exit_selection))
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_FILE_MANAGER -> openFileManager()
                MENU_PAUSE_ALL -> viewModel.pauseAll()
                MENU_RESUME_ALL -> viewModel.resumeAll()
                MENU_SELECT_ALL -> viewModel.selectAllVisible(viewModel.uiState.value.items)
                MENU_EXIT_SELECTION -> viewModel.exitSelection()
            }
            true
        }
        menu.show()
    }

    private fun openFileManager() {
        startActivity(com.example.downloadmanager.ui.files.FileManagementActivity.intent(requireContext()))
    }

    private fun showItemMenu(item: DownloadItem, anchor: View) {
        val menu = PopupMenu(requireContext(), anchor)
        var order = 0
        if (item.canOpen()) {
            menu.menu.add(0, MENU_OPEN, order++, getString(R.string.action_open))
            menu.menu.add(0, MENU_SHARE, order++, getString(R.string.action_share))
        }
        menu.menu.add(0, MENU_COPY_LINK, order++, getString(R.string.action_copy_link))
        menu.menu.add(0, MENU_DETAIL, order++, getString(R.string.action_detail))
        if (item.canOpen()) {
            menu.menu.add(0, MENU_SHA256, order++, getString(R.string.action_sha256))
        }
        menu.menu.add(0, MENU_DELETE_TASK, order++, getString(R.string.action_delete_task))
        menu.menu.add(0, MENU_DELETE_TASK_AND_FILE, order++, getString(R.string.action_delete_task_and_file))

        menu.setOnMenuItemClickListener { mi ->
            when (mi.itemId) {
                MENU_OPEN -> openFile(item)
                MENU_SHARE -> shareFile(item)
                MENU_COPY_LINK -> copyLink(item)
                MENU_DETAIL -> openDetail(item.id)
                MENU_SHA256 -> verifySha256(item)
                MENU_DELETE_TASK -> confirmDeleteTask(item)
                MENU_DELETE_TASK_AND_FILE -> confirmDeleteTaskAndFile(item)
            }
            true
        }
        menu.show()
    }

    private fun setupActions() {
        binding.fabAdd.setOnClickListener { openAddEntry() }
        binding.batchPauseButton.setOnClickListener { viewModel.batchAction(DownloadAction.PAUSE, viewModel.uiState.value.items) }
        binding.batchResumeButton.setOnClickListener { viewModel.batchAction(DownloadAction.RESUME, viewModel.uiState.value.items) }
        binding.batchRetryButton.setOnClickListener { viewModel.batchAction(DownloadAction.RETRY, viewModel.uiState.value.items) }
        binding.batchDeleteButton.setOnClickListener { confirmBatchDelete() }
        binding.selectAllButton.setOnClickListener { viewModel.toggleSelectAll(viewModel.uiState.value.items) }
        binding.selectionCloseButton.setOnClickListener { viewModel.exitSelection() }
    }

    /**
     * 添加入口：主动读取一次剪贴板。
     * 有有效 URL → 预填下载确认弹窗；无有效 URL / 普通文本 → 打开手动输入界面。
     */
    private fun openAddEntry() {
        val url = linkCapture.readClipboardUrl()
        if (url != null) {
            showConfirmDialog(url)
        } else {
            openAddSheet()
        }
    }

    private fun showConfirmDialog(url: String) {
        val fm = requireActivity().supportFragmentManager
        if (fm.findFragmentByTag(DownloadConfirmDialog.TAG) != null) return
        DownloadConfirmDialog.newInstance(url).show(fm, DownloadConfirmDialog.TAG)
    }

    // ---------------------------------------------------------------------------------------------
    // 删除确认
    // ---------------------------------------------------------------------------------------------

    /** 仅删除任务记录：明确告知不会删除本地文件 */
    private fun confirmDeleteTask(item: DownloadItem) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.delete_task_confirm_title)
            .setMessage(R.string.delete_task_confirm_message)
            .setPositiveButton(R.string.action_delete) { _, _ ->
                viewModel.onAction(DownloadAction.DELETE_TASK, item.id)
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    /** 删除任务及本地文件：二次确认（不可恢复） */
    private fun confirmDeleteTaskAndFile(item: DownloadItem) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.delete_task_file_confirm_title)
            .setMessage(R.string.delete_task_file_confirm_message)
            .setPositiveButton(R.string.action_delete) { _, _ ->
                viewModel.onAction(DownloadAction.DELETE_TASK_AND_FILE, item.id)
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    /** 批量删除：确认弹窗展示涉及的文件数量 */
    private fun confirmBatchDelete() {
        val count = viewModel.uiState.value.selectedIds.size
        if (count <= 0) return
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.delete_task_file_confirm_title)
            .setMessage(getString(R.string.delete_batch_confirm_message, count))
            .setPositiveButton(R.string.action_delete) { _, _ ->
                viewModel.batchAction(DownloadAction.DELETE_TASK_AND_FILE, viewModel.uiState.value.items)
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun onPrimaryAction(item: DownloadItem) {
        when (item.primaryAction) {
            PrimaryAction.PAUSE -> viewModel.onAction(DownloadAction.PAUSE, item.id)
            PrimaryAction.RESUME -> viewModel.onAction(DownloadAction.RESUME, item.id)
            PrimaryAction.RETRY -> viewModel.onAction(DownloadAction.RETRY, item.id)
            PrimaryAction.OPEN -> openFile(item)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 打开 / 分享 / 复制链接 / SHA-256
    // ---------------------------------------------------------------------------------------------

    private fun openFile(item: DownloadItem) {
        if (!item.canOpen()) return
        val file = File(item.filePath)
        if (!file.exists()) {
            toast(R.string.file_not_found)
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(fileUri(file), mimeTypeOf(item.fileName))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            toast(R.string.no_app_open)
        }
    }

    private fun shareFile(item: DownloadItem) {
        if (!item.canOpen()) return
        val file = File(item.filePath)
        if (!file.exists()) {
            toast(R.string.file_not_found)
            return
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeTypeOf(item.fileName)
            putExtra(Intent.EXTRA_STREAM, fileUri(file))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent.createChooser(intent, getString(R.string.action_share)))
        } catch (_: Exception) {
            toast(R.string.no_app_open)
        }
    }

    private fun copyLink(item: DownloadItem) {
        copyToClipboard(getString(R.string.label_download_link), item.url)
    }

    private fun verifySha256(item: DownloadItem) {
        if (!item.canOpen()) return
        val file = File(item.filePath)
        if (!file.exists()) {
            toast(R.string.file_not_found)
            return
        }
        viewLifecycleOwner.lifecycleScope.launch {
            val hash = withContext(Dispatchers.IO) { Sha256.computeHex(file) }
            if (hash == null) {
                toast(R.string.sha256_failed)
            } else {
                showSha256Dialog(hash)
            }
        }
    }

    private fun showSha256Dialog(hash: String) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.action_sha256)
            .setMessage(hash)
            .setPositiveButton(R.string.action_copy) { _, _ -> copyToClipboard(getString(R.string.label_sha256), hash) }
            .setNegativeButton(R.string.action_close, null)
            .show()
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        toast(R.string.copied_toast)
    }

    private fun fileUri(file: File): Uri =
        FileProvider.getUriForFile(requireContext(), "${requireContext().packageName}.fileprovider", file)

    private fun mimeTypeOf(fileName: String): String {
        val ext = fileName.substringAfterLast('.', missingDelimiterValue = "")
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.lowercase())
            ?: "application/octet-stream"
    }

    private fun toast(resId: Int) {
        Toast.makeText(requireContext(), resId, Toast.LENGTH_SHORT).show()
    }

    private fun hideKeyboard(view: View) {
        val imm = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(view.windowToken, 0)
    }

    private fun openAddSheet() {
        AddDownloadBottomSheet().show(childFragmentManager, AddDownloadBottomSheet::class.java.simpleName)
    }

    private fun openDetail(taskId: Long) {
        startActivity(DownloadDetailActivity.intent(requireContext(), taskId))
    }

    private fun observe() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.uiState.collect { render(it) } }
                launch {
                    viewModel.events.collect { event ->
                        if (event is UiEvent.ShowMessage) {
                            Toast.makeText(requireContext(), event.message, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
    }

    private fun render(state: HomeUiState) {
        adapter.submitList(state.items)
        adapter.updateSelection(state.selectionMode, state.selectedIds)

        binding.totalSpeedText.text = if (state.totalSpeedBps > 0L) {
            FileNameUtils.formatSpeed(state.totalSpeedBps)
        } else {
            ""
        }
        binding.downloadingCountText.text = getString(R.string.downloading_count, state.downloadingCount)

        val counts = state.categoryCounts
        binding.chipAll.text = getString(R.string.category_all_count, counts[DownloadCategory.ALL] ?: 0)
        binding.chipDownloading.text = getString(R.string.category_downloading_count, counts[DownloadCategory.DOWNLOADING] ?: 0)
        binding.chipCompleted.text = getString(R.string.category_completed_count, counts[DownloadCategory.COMPLETED] ?: 0)
        binding.chipPaused.text = getString(R.string.category_paused_count, counts[DownloadCategory.PAUSED] ?: 0)
        binding.chipFailed.text = getString(R.string.category_failed_count, counts[DownloadCategory.FAILED] ?: 0)
        binding.chipWaiting.text = getString(R.string.category_waiting_count, counts[DownloadCategory.WAITING] ?: 0)

        // 同步分类 Tab 选中态（旋转/重建后恢复）
        binding.chipAll.isChecked = state.category == DownloadCategory.ALL
        binding.chipDownloading.isChecked = state.category == DownloadCategory.DOWNLOADING
        binding.chipCompleted.isChecked = state.category == DownloadCategory.COMPLETED
        binding.chipPaused.isChecked = state.category == DownloadCategory.PAUSED
        binding.chipFailed.isChecked = state.category == DownloadCategory.FAILED
        binding.chipWaiting.isChecked = state.category == DownloadCategory.WAITING

        // 搜索栏：展开或存在搜索词时显示
        binding.searchBar.isVisible = state.searchExpanded || state.query.isNotEmpty()
        if (binding.searchInput.text.toString() != state.query) {
            binding.searchInput.setText(state.query)
        }

        val showEmpty = state.isLoaded && state.items.isEmpty()
        binding.emptyView.isVisible = showEmpty
        binding.taskList.isVisible = !showEmpty
        if (showEmpty) {
            binding.emptyView.text = getString(
                if (state.query.isNotBlank()) R.string.search_empty else R.string.empty_tasks
            )
        }

        binding.selectionBar.isVisible = state.selectionMode
        binding.selectionCountText.text = getString(R.string.selected_count, state.selectedIds.size)
        val visibleIds = state.items.map { it.id }.toSet()
        val allSelected = visibleIds.isNotEmpty() && visibleIds.all { it in state.selectedIds }
        binding.selectAllButton.setText(
            if (allSelected) R.string.action_deselect_all else R.string.action_select_all
        )

        backCallback.isEnabled = state.selectionMode || state.searchExpanded
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val KEY_LIST_STATE = "key_list_state"

        private const val MENU_OPEN = 1
        private const val MENU_SHARE = 2
        private const val MENU_COPY_LINK = 3
        private const val MENU_DETAIL = 4
        private const val MENU_SHA256 = 5
        private const val MENU_DELETE_TASK = 6
        private const val MENU_DELETE_TASK_AND_FILE = 7

        private const val MENU_SELECT_ALL = 100
        private const val MENU_EXIT_SELECTION = 101
        private const val MENU_FILE_MANAGER = 102
        private const val MENU_PAUSE_ALL = 103
        private const val MENU_RESUME_ALL = 104
    }
}
