package com.example.downloadmanager.ui.files

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.EditText
import androidx.activity.OnBackPressedCallback
import androidx.activity.addCallback
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.downloadmanager.R
import com.example.downloadmanager.databinding.ActivityFileManagementBinding
import com.example.downloadmanager.domain.model.FileEntry
import com.example.downloadmanager.domain.model.StorageType
import com.example.downloadmanager.ui.common.UiEvent
import com.example.downloadmanager.ui.common.enableWorkshopEdgeToEdge
import com.example.downloadmanager.ui.common.notice
import com.example.downloadmanager.ui.detail.FileDetailActivity
import com.example.downloadmanager.util.FileNameUtils
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

/**
 * 文件管理中心（按原型交互）：
 * 单击文件打开 / 长按进入多选 / 右侧更多 = 单项菜单；
 * 顶部排序（名称/大小/时间/类型）、底部视图切换（列表/网格）、按文件名搜索、按类型分类；
 * 多选底部操作面板：打开 / 分享 / 重命名 / 详情 / 删除 / 全选（打开与重命名、详情仅单选可用）。
 */
@AndroidEntryPoint
class FileManagementActivity : AppCompatActivity() {

    private lateinit var binding: ActivityFileManagementBinding
    private var currentGrid: Boolean = false
    private val viewModel: FileManagementViewModel by viewModels()

    private val adapter = FileAdapter(
        onClick = { entry ->
            val s = viewModel.uiState.value
            if (s.selectionMode) viewModel.toggleSelection(entry.key) else openFile(entry)
        },
        onLongClick = { entry -> viewModel.startSelection(entry.key) },
        onToggleSelection = { entry -> viewModel.toggleSelection(entry.key) },
        onMore = { entry, anchor -> showItemMenu(entry, anchor) }
    )

    private lateinit var backCallback: OnBackPressedCallback

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableWorkshopEdgeToEdge()
        binding = ActivityFileManagementBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyInsets()

        binding.fileList.adapter = adapter
        binding.fileList.layoutManager = LinearLayoutManager(this)
        // 关闭变更动画：多选勾选时避免整卡交叉淡入淡出闪烁
        (binding.fileList.itemAnimator as? androidx.recyclerview.widget.SimpleItemAnimator)
            ?.supportsChangeAnimations = false
        currentGrid = false

        setupButtons()
        setupChips()
        setupSearch()
        observe()

        backCallback = onBackPressedDispatcher.addCallback(this) {
            if (viewModel.uiState.value.selectionMode) {
                viewModel.exitSelection()
            } else {
                finish()
            }
        }
        backCallback.isEnabled = false
    }

    private fun applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(0, bars.top, 0, 0)
            insets
        }
    }

    private fun setupButtons() {
        binding.backButton.setOnClickListener { finish() }
        binding.sortButton.setOnClickListener { showSortMenu() }
        binding.refreshButton.setOnClickListener { viewModel.refresh() }
        // 顶栏视图切换：列表 / 网格快速切换
        binding.viewToggleButton.setOnClickListener {
            viewModel.setViewGrid(!viewModel.uiState.value.viewGrid)
        }

        // 多选面板
        binding.selectionCloseButton.setOnClickListener { viewModel.exitSelection() }
        binding.panelCloseButton.setOnClickListener { viewModel.exitSelection() }
        // 全选 / 取消全选：全部选中时清空选择（停留在多选态，格子变「全选」），否则全选可见项
        binding.panelSelectAllButton.setOnClickListener {
            val s = viewModel.uiState.value
            if (s.filtered.isNotEmpty() && s.selectedKeys.size == s.filtered.size) {
                viewModel.clearSelection()
            } else {
                viewModel.selectAllVisible()
            }
        }
        binding.panelOpenButton.setOnClickListener { singleOrNothing { openFile(it) } }
        binding.panelShareButton.setOnClickListener { singleOrNothing { shareFile(it) } }
        binding.panelRenameButton.setOnClickListener { singleOrNothing { promptRename(it) } }
        binding.panelDetailButton.setOnClickListener { singleOrNothing { openDetail(it) } }
        binding.panelDeleteButton.setOnClickListener {
            val entries = viewModel.uiState.value.selectedEntries
            if (entries.isEmpty()) return@setOnClickListener
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.file_delete_confirm_title)
                .setMessage(getString(R.string.file_delete_batch_confirm_message, entries.size))
                .setPositiveButton(R.string.action_delete) { _, _ -> viewModel.delete(entries) }
                .setNegativeButton(R.string.action_cancel, null)
                .show()
        }
    }

    /** 多选面板的单选动作：仅恰好选中 1 项时可用 */
    private fun singleOrNothing(action: (FileEntry) -> Unit) {
        val entries = viewModel.uiState.value.selectedEntries
        if (entries.size == 1) action(entries.first())
    }

    private fun setupChips() {
        binding.chipAll.setOnClickListener { viewModel.setCategory(FileCategory.ALL) }
        binding.chipImage.setOnClickListener { viewModel.setCategory(FileCategory.IMAGE) }
        binding.chipVideo.setOnClickListener { viewModel.setCategory(FileCategory.VIDEO) }
        binding.chipAudio.setOnClickListener { viewModel.setCategory(FileCategory.AUDIO) }
        binding.chipDocument.setOnClickListener { viewModel.setCategory(FileCategory.DOCUMENT) }
        binding.chipArchive.setOnClickListener { viewModel.setCategory(FileCategory.ARCHIVE) }
        binding.chipOther.setOnClickListener { viewModel.setCategory(FileCategory.OTHER) }
    }

    private fun setupSearch() {
        binding.searchInput.doAfterTextChanged { text ->
            viewModel.setQuery(text?.toString().orEmpty())
        }
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.uiState.collect { render(it) } }
                launch {
                    viewModel.events.collect { event ->
                        if (event is UiEvent.ShowMessage) {
                            binding.root.notice(event.message)
                        }
                    }
                }
            }
        }
    }

    private fun render(state: FileUiState) {
        adapter.submitList(state.filtered)
        adapter.updateSelection(state.selectionMode, state.selectedKeys)
        binding.loadingView.isVisible = state.loading
        val empty = !state.loading && state.filtered.isEmpty()
        binding.emptyView.isVisible = empty
        binding.fileList.isVisible = !empty

        // 视图切换：列表 / 网格（两列）；仅在模式变化时重建 LayoutManager，否则整列表会重排闪烁
        if (state.viewGrid != currentGrid) {
            currentGrid = state.viewGrid
            binding.fileList.layoutManager = if (state.viewGrid) GridLayoutManager(this, 2) else LinearLayoutManager(this)
        }
        binding.viewToggleButton.setImageResource(
            if (state.viewGrid) R.drawable.ic_view_list else R.drawable.ic_view_grid
        )

        // 两态顶栏
        binding.browseHeader.isVisible = !state.selectionMode
        binding.selectionHeader.isVisible = state.selectionMode
        binding.selectionCountText.text = getString(R.string.selection_count_title, state.selectedKeys.size)
        binding.panelCountText.text = getString(R.string.selection_count_title, state.selectedKeys.size)

        // 多选操作面板
        binding.selectionPanel.isVisible = state.selectionMode
        val selected = state.selectedEntries
        binding.statsText.text = if (state.selectionMode) {
            getString(
                R.string.file_stats_line,
                selected.size,
                FileNameUtils.formatBytes(selected.sumOf { it.size })
            )
        } else {
            getString(
                R.string.file_stats_line,
                state.filtered.size,
                FileNameUtils.formatBytes(state.filtered.sumOf { it.size })
            )
        }

        // 单选动作的可用性
        val single = selected.size == 1
        listOf(binding.panelOpenButton, binding.panelShareButton, binding.panelRenameButton, binding.panelDetailButton)
            .forEach { it.alpha = if (single) 1f else 0.4f }
        binding.panelOpenButton.isEnabled = single
        binding.panelShareButton.isEnabled = single
        binding.panelRenameButton.isEnabled = single
        binding.panelDetailButton.isEnabled = single
        binding.panelSelectAllText.setText(
            if (state.filtered.isNotEmpty() && state.selectedKeys.size == state.filtered.size)
                R.string.action_deselect_all else R.string.action_select_all
        )

        binding.chipAll.isChecked = state.category == FileCategory.ALL
        binding.chipImage.isChecked = state.category == FileCategory.IMAGE
        binding.chipVideo.isChecked = state.category == FileCategory.VIDEO
        binding.chipAudio.isChecked = state.category == FileCategory.AUDIO
        binding.chipDocument.isChecked = state.category == FileCategory.DOCUMENT
        binding.chipArchive.isChecked = state.category == FileCategory.ARCHIVE
        binding.chipOther.isChecked = state.category == FileCategory.OTHER

        backCallback.isEnabled = state.selectionMode
    }

    private fun showSortMenu() {
        val menu = PopupMenu(ContextThemeWrapper(this, R.style.ThemeOverlay_Alembic_Popup), binding.sortButton)
        val options = listOf(
            FileSort.NAME_ASC to R.string.sort_name_asc,
            FileSort.NAME_DESC to R.string.sort_name_desc,
            FileSort.SIZE_DESC to R.string.sort_size_desc,
            FileSort.SIZE_ASC to R.string.sort_size_asc,
            FileSort.DATE_DESC to R.string.sort_newest,
            FileSort.DATE_ASC to R.string.sort_oldest,
            FileSort.TYPE_ASC to R.string.sort_type
        )
        options.forEachIndexed { i, (_, label) -> menu.menu.add(0, i, i, getString(label)) }
        menu.menu.setGroupCheckable(0, true, true)
        val cur = options.indexOfFirst { it.first == viewModel.uiState.value.sort }
        if (cur >= 0) menu.menu.findItem(cur).isChecked = true
        menu.setOnMenuItemClickListener { item ->
            viewModel.setSort(options[item.itemId].first)
            true
        }
        menu.show()
    }

    // ---------------------------------------------------------------------------------------------
    // 文件操作
    // ---------------------------------------------------------------------------------------------

    private fun showItemMenu(entry: FileEntry, anchor: View) {
        val menu = PopupMenu(ContextThemeWrapper(this, R.style.ThemeOverlay_Alembic_Popup), anchor)
        var order = 0
        menu.menu.add(0, MENU_OPEN, order++, getString(R.string.file_action_open))
        menu.menu.add(0, MENU_SHARE, order++, getString(R.string.file_action_share))
        menu.menu.add(0, MENU_RENAME, order++, getString(R.string.file_action_rename))
        menu.menu.add(0, MENU_DETAIL, order++, getString(R.string.file_action_detail))
        menu.menu.add(0, MENU_COPY_PATH, order++, getString(R.string.file_action_copy_path))
        menu.menu.add(0, MENU_DELETE, order++, getString(R.string.file_action_delete))
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_OPEN -> openFile(entry)
                MENU_SHARE -> shareFile(entry)
                MENU_RENAME -> promptRename(entry)
                MENU_DETAIL -> openDetail(entry)
                MENU_COPY_PATH -> copyPath(entry)
                MENU_DELETE -> confirmDelete(entry)
            }
            true
        }
        menu.show()
    }

    private fun openFile(entry: FileEntry) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uriOf(entry), mimeOf(entry))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            toast(R.string.no_app_open)
        }
    }

    private fun shareFile(entry: FileEntry) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeOf(entry)
            putExtra(Intent.EXTRA_STREAM, uriOf(entry))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent.createChooser(intent, getString(R.string.file_action_share)))
        } catch (_: Exception) {
            toast(R.string.no_app_open)
        }
    }

    private fun promptRename(entry: FileEntry) {
        val input = EditText(this).apply {
            setText(entry.name)
            setSelection(entry.name.length)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.file_rename_title)
            .setView(input)
            .setPositiveButton(R.string.action_confirm) { _, _ ->
                val newName = input.text?.toString().orEmpty()
                if (newName.isNotBlank() && newName != entry.name) viewModel.rename(entry, newName)
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun confirmDelete(entry: FileEntry) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.file_delete_confirm_title)
            .setMessage(getString(R.string.file_delete_confirm_message, entry.name))
            .setPositiveButton(R.string.action_delete) { _, _ -> viewModel.delete(entry) }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun openDetail(entry: FileEntry) {
        startActivity(FileDetailActivity.intent(this, entry))
    }

    private fun copyPath(entry: FileEntry) {
        val text = entry.file?.absolutePath ?: entry.uri?.toString() ?: entry.name
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(getString(R.string.file_properties_title), text))
        toast(R.string.copied_toast)
    }

    // ---------------------------------------------------------------------------------------------

    private fun uriOf(entry: FileEntry): android.net.Uri = when (entry.storageType) {
        StorageType.PUBLIC -> androidx.core.content.FileProvider.getUriForFile(
            this,
            "${packageName}.fileprovider",
            entry.file!!
        )
        StorageType.SAF -> entry.uri!!
    }

    private fun mimeOf(entry: FileEntry): String =
        entry.mimeType ?: run {
            val ext = entry.name.substringAfterLast('.', missingDelimiterValue = "")
            android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.lowercase())
                ?: "application/octet-stream"
        }

    private fun toast(resId: Int) {
        binding.root.notice(getString(resId))
    }

    companion object {
        private const val MENU_OPEN = 1
        private const val MENU_SHARE = 2
        private const val MENU_RENAME = 3
        private const val MENU_DELETE = 4
        private const val MENU_DETAIL = 5
        private const val MENU_COPY_PATH = 6

        fun intent(context: Context): Intent = Intent(context, FileManagementActivity::class.java)
    }
}
