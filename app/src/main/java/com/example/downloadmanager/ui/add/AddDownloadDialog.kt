package com.example.downloadmanager.ui.add

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.downloadmanager.R
import com.example.downloadmanager.data.storage.DownloadStorageManager
import com.example.downloadmanager.databinding.DialogAddDownloadBinding
import com.example.downloadmanager.util.FileNameUtils
import com.example.downloadmanager.util.LinkCapture
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 添加下载弹层（底部 BottomSheet，布局参考 IDM+ 的「下载文件」对话框）。
 *
 * 只保留本应用真实支持的能力：链接输入 / 从剪贴板粘贴、文件名、真实大小探测、保存路径。
 * 创建任务仍复用 [AddDownloadViewModel] → Repository.createTask。
 */
@AndroidEntryPoint
class AddDownloadDialog : BottomSheetDialogFragment() {

    private var _binding: DialogAddDownloadBinding? = null
    private val binding get() = _binding!!
    private val viewModel: AddDownloadViewModel by viewModels()

    @Inject
    lateinit var storageManager: DownloadStorageManager

    @Inject
    lateinit var linkCapture: LinkCapture

    private var autoFilledName: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NORMAL, R.style.ThemeOverlay_Alembic_BottomSheet)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = DialogAddDownloadBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.dirText.text = currentDownloadDir()

        val savedUrl = savedInstanceState?.getString(KEY_URL)
        val savedName = savedInstanceState?.getString(KEY_NAME)
        val savedAuto = savedInstanceState?.getString(KEY_AUTO_NAME)

        val initialUrl = savedUrl ?: arguments?.getString(ARG_URL).orEmpty()
        if (savedAuto != null) autoFilledName = savedAuto
        if (savedName != null) binding.fileNameInput.setText(savedName)

        if (initialUrl.isNotEmpty()) {
            binding.urlInput.setText(initialUrl)
            binding.urlInput.setSelection(initialUrl.length)
            val currentName = binding.fileNameInput.text?.toString().orEmpty()
            if (currentName.isEmpty()) {
                val inferred = FileNameUtils.inferFromUrl(initialUrl)
                autoFilledName = inferred
                binding.fileNameInput.setText(inferred)
                binding.fileNameInput.setSelection(inferred.length)
            }
            viewModel.probe(initialUrl, 0)
        }

        setupInputs()
        observe()
    }

    override fun onStart() {
        super.onStart()
        (dialog as? BottomSheetDialog)?.behavior?.apply {
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
        }
        dialog?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_URL, binding.urlInput.text?.toString().orEmpty())
        outState.putString(KEY_NAME, binding.fileNameInput.text?.toString().orEmpty())
        outState.putString(KEY_AUTO_NAME, autoFilledName)
    }

    private fun setupInputs() {
        binding.urlInput.doAfterTextChanged { text ->
            // 链接自动探测：带防抖，输入停止 600ms 后自动发起
            viewModel.probe(text?.toString().orEmpty())
            val url = text?.toString()?.trim().orEmpty()
            val current = binding.fileNameInput.text?.toString().orEmpty()
            val isAutoFilled = current.isEmpty() || current == autoFilledName
            if (url.isEmpty() || (!url.startsWith("http://") && !url.startsWith("https://"))) {
                if (current == autoFilledName && current.isNotEmpty()) {
                    autoFilledName = ""
                    binding.fileNameInput.setText("")
                }
                binding.sizeResultText.text = ""
                return@doAfterTextChanged
            }
            if (isAutoFilled) {
                val inferred = FileNameUtils.inferFromUrl(url)
                autoFilledName = inferred
                if (current != inferred) {
                    binding.fileNameInput.setText(inferred)
                    binding.fileNameInput.setSelection(inferred.length)
                }
            }
        }

        binding.pasteButton.setOnClickListener {
            val url = linkCapture.readClipboardUrl()
            if (url != null) {
                binding.urlInput.setText(url)
                binding.urlInput.setSelection(url.length)
                viewModel.probe(url, 0)
            } else {
                Toast.makeText(requireContext(), R.string.clipboard_no_link, Toast.LENGTH_SHORT).show()
            }
        }

        if (binding.urlInput.text.isNullOrBlank()) {
            binding.sizeResultText.text = getString(R.string.probe_idle_hint)
        }

        binding.cancelButton.setOnClickListener { dismiss() }
        binding.startButton.setOnClickListener {
            viewModel.startDownload(
                url = binding.urlInput.text?.toString().orEmpty(),
                fileName = binding.fileNameInput.text?.toString().orEmpty()
            )
        }
    }

    private fun observe() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { state -> renderProbe(state) }
                }
                launch {
                    viewModel.events.collect { event ->
                        when (event) {
                            AddUiEvent.Created -> dismiss()
                            is AddUiEvent.Message ->
                                Toast.makeText(requireContext(), event.text, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
    }

    private fun renderProbe(state: AddUiState) {
        val result = state.probeResult
        if (result == null) {
            binding.sizeResultText.text = when {
                state.probing -> getString(R.string.probe_running)
                binding.urlInput.text.isNullOrBlank() -> getString(R.string.probe_idle_hint)
                else -> ""
            }
            return
        }
        val size = FileNameUtils.formatBytes(result.fileSize)
        val range = if (result.supportsRange) "支持分段" else "不支持分段"
        binding.sizeResultText.text = getString(R.string.probe_result, size, range)

        // 服务端 Content-Disposition 建议名：仅当用户尚未手动修改时自动填充
        val suggested = result.suggestedName
        if (!suggested.isNullOrBlank()) {
            val current = binding.fileNameInput.text?.toString().orEmpty()
            if (current.isEmpty() || current == autoFilledName) {
                autoFilledName = FileNameUtils.sanitize(suggested)
                binding.fileNameInput.setText(autoFilledName)
                binding.fileNameInput.setSelection(autoFilledName.length)
            }
        }
    }

    private fun currentDownloadDir(): String = storageManager.displayName()

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val ARG_URL = "arg_url"
        private const val KEY_URL = "key_url"
        private const val KEY_NAME = "key_name"
        private const val KEY_AUTO_NAME = "key_auto_name"
        const val TAG = "AddDownloadDialog"

        fun newInstance(url: String?): AddDownloadDialog = AddDownloadDialog().apply {
            if (!url.isNullOrBlank()) {
                arguments = Bundle().apply { putString(ARG_URL, url) }
            }
        }
    }
}
