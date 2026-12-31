package com.example.downloadmanager.ui.files

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.EditText
import androidx.appcompat.widget.PopupMenu
import android.view.ContextThemeWrapper
import com.example.downloadmanager.ui.common.notice
import com.example.downloadmanager.ui.common.enableWorkshopEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.downloadmanager.R
import com.example.downloadmanager.databinding.ActivityFileManagementBinding
import com.example.downloadmanager.domain.model.FileEntry
import com.example.downloadmanager.domain.model.StorageType
import com.example.downloadmanager.ui.common.UiEvent
import com.example.downloadmanager.util.FileNameUtils
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 文件管理中心：扫描真实磁盘文件（公共目录 / SAF 目录），支持分类、搜索、排序与文件操作。
 */
@AndroidEntryPoint
class FileManagementActivity : AppCompatActivity() {

    private lateinit var binding: ActivityFileManagementBinding
    private val viewModel: FileManagementViewModel by viewModels()

    private val adapter = FileAdapter(
        onClick = { entry -> openFile(entry) },
        onMore = { entry, anchor -> showItemMenu(entry, anchor) }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableWorkshopEdgeToEdge()
        binding = ActivityFileManagementBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyInsets()

        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.inflateMenu(R.menu.menu_file_management)
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_refresh -> { viewModel.refresh(); true }
                R.id.action_sort -> { showSortMenu(); true }
                else -> false
            }
        }

        binding.fileList.layoutManager = LinearLayoutManager(this)
        binding.fileList.adapter = adapter

        setupChips()
        setupSearch()
        observe()
    }

    private fun applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(0, bars.top, 0, 0)
            insets
        }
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
        binding.loadingView.isVisible = state.loading
        val empty = !state.loading && state.filtered.isEmpty()
        binding.emptyView.isVisible = empty
        binding.fileList.isVisible = !empty

        binding.chipAll.isChecked = state.category == FileCategory.ALL
        binding.chipImage.isChecked = state.category == FileCategory.IMAGE
        binding.chipVideo.isChecked = state.category == FileCategory.VIDEO
        binding.chipAudio.isChecked = state.category == FileCategory.AUDIO
        binding.chipDocument.isChecked = state.category == FileCategory.DOCUMENT
        binding.chipArchive.isChecked = state.category == FileCategory.ARCHIVE
        binding.chipOther.isChecked = state.category == FileCategory.OTHER
    }

    private fun showSortMenu() {
        val menu = PopupMenu(ContextThemeWrapper(this, R.style.ThemeOverlay_Alembic_Popup), findViewById(R.id.toolbar))
        val options = listOf(
            FileSort.DATE_DESC to R.string.sort_newest,
            FileSort.DATE_ASC to R.string.sort_oldest,
            FileSort.NAME_ASC to R.string.sort_name_asc,
            FileSort.NAME_DESC to R.string.sort_name_desc,
            FileSort.SIZE_DESC to R.string.sort_size_desc,
            FileSort.SIZE_ASC to R.string.sort_size_asc
        )
        options.forEachIndexed { i, (_, label) -> menu.menu.add(0, i, i, getString(label)) }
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
        menu.menu.add(0, MENU_PROPERTIES, order++, getString(R.string.file_action_properties))
        menu.menu.add(0, MENU_COPY_PATH, order++, getString(R.string.file_action_copy_path))
        menu.menu.add(0, MENU_DELETE, order++, getString(R.string.file_action_delete))
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_OPEN -> openFile(entry)
                MENU_SHARE -> shareFile(entry)
                MENU_RENAME -> promptRename(entry)
                MENU_PROPERTIES -> showProperties(entry)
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

    private fun showProperties(entry: FileEntry) {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(entry.lastModified))
        val path = entry.file?.absolutePath ?: entry.uri?.toString() ?: entry.name
        val message = buildString {
            append(getString(R.string.file_prop_name, entry.name)).append('\n')
            append(getString(R.string.file_prop_size, FileNameUtils.formatBytes(entry.size))).append('\n')
            append(getString(R.string.file_prop_time, time)).append('\n')
            append(getString(R.string.file_prop_type, entry.mimeType ?: "未知")).append('\n')
            append(getString(R.string.file_prop_path, path))
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.file_properties_title)
            .setMessage(message)
            .setPositiveButton(R.string.action_close, null)
            .show()
    }

    private fun copyPath(entry: FileEntry) {
        val text = entry.file?.absolutePath ?: entry.uri?.toString() ?: entry.name
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(getString(R.string.file_properties_title), text))
        toast(R.string.copied_toast)
    }

    // ---------------------------------------------------------------------------------------------

    private fun uriOf(entry: FileEntry): Uri = when (entry.storageType) {
        StorageType.PUBLIC -> FileProvider.getUriForFile(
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
        private const val MENU_PROPERTIES = 5
        private const val MENU_COPY_PATH = 6

        fun intent(context: Context): Intent = Intent(context, FileManagementActivity::class.java)
    }
}
