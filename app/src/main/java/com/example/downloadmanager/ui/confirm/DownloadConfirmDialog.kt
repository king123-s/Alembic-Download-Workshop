package com.example.downloadmanager.ui.confirm

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.downloadmanager.data.storage.DownloadStorageManager
import com.example.downloadmanager.databinding.DialogDownloadConfirmBinding
import com.example.downloadmanager.ui.add.AddDownloadViewModel
import com.example.downloadmanager.ui.add.AddUiEvent
import com.example.downloadmanager.util.FileNameUtils
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 下载确认弹窗：展示 URL、文件名（可编辑）、文件大小（真实探测）、文件类型、保存位置，
 * 用户点击「开始下载」后复用 AddDownloadViewModel 创建真实下载任务。
 */
@AndroidEntryPoint
class DownloadConfirmDialog : BottomSheetDialogFragment() {

    private var _binding: DialogDownloadConfirmBinding? = null
    private val binding get() = _binding!!
    private val viewModel: AddDownloadViewModel by viewModels()

    @Inject
    lateinit var storageManager: DownloadStorageManager

    private val url: String get() = requireArguments().getString(ARG_URL).orEmpty()
    private var autoName: String = ""

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = DialogDownloadConfirmBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.urlText.text = url
        autoName = viewModel.inferredName(url)
        binding.fileNameInput.setText(savedInstanceState?.getString(KEY_NAME) ?: autoName)
        updateType(binding.fileNameInput.text?.toString().orEmpty())
        binding.pathText.text = currentDownloadDir()
        viewModel.probe(url)

        binding.fileNameInput.doAfterTextChanged { text ->
            updateType(text?.toString().orEmpty())
        }

        binding.cancelButton.setOnClickListener { dismiss() }
        binding.startButton.setOnClickListener {
            viewModel.startDownload(url, binding.fileNameInput.text?.toString().orEmpty())
        }

        observe()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_NAME, binding.fileNameInput.text?.toString().orEmpty())
    }

    private fun observe() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.uiState.collect { renderProbe(it) } }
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

    private fun renderProbe(state: com.example.downloadmanager.ui.add.AddUiState) {
        val result = state.probeResult
        if (result == null) {
            binding.sizeValue.text = getString(com.example.downloadmanager.R.string.size_unknown)
            return
        }
        binding.sizeValue.text = FileNameUtils.formatBytes(result.fileSize)
        // 服务端 Content-Disposition 建议名：仅当用户尚未手动修改时自动填充（优先级高于 URL 推断）
        val suggested = result.suggestedName
        if (!suggested.isNullOrBlank()) {
            val current = binding.fileNameInput.text?.toString().orEmpty()
            if (current.isEmpty() || current == autoName) {
                autoName = FileNameUtils.sanitize(suggested)
                binding.fileNameInput.setText(autoName)
                binding.fileNameInput.setSelection(autoName.length)
                updateType(autoName)
            }
        }
    }

    private fun updateType(fileName: String) {
        binding.typeValue.text = typeLabel(fileName)
    }

    private fun typeLabel(name: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot > 0 && dot < name.length - 1) name.substring(dot).lowercase() else "未知"
    }

    private fun currentDownloadDir(): String = storageManager.displayName()

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val ARG_URL = "arg_url"
        private const val KEY_NAME = "key_name"
        const val TAG = "DownloadConfirmDialog"

        fun newInstance(url: String): DownloadConfirmDialog = DownloadConfirmDialog().apply {
            arguments = Bundle().apply { putString(ARG_URL, url) }
        }
    }
}
