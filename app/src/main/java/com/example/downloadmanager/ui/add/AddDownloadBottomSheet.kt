package com.example.downloadmanager.ui.add

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.downloadmanager.R
import com.example.downloadmanager.data.storage.DownloadStorageManager
import com.example.downloadmanager.databinding.SheetAddDownloadBinding
import com.example.downloadmanager.util.FileNameUtils
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 添加下载：BottomSheetDialogFragment。
 * 只负责表单输入与展示真实的探测结果，创建动作交给 AddDownloadViewModel。
 */
@AndroidEntryPoint
class AddDownloadBottomSheet : BottomSheetDialogFragment() {

    private var _binding: SheetAddDownloadBinding? = null
    private val binding get() = _binding!!
    private val viewModel: AddDownloadViewModel by viewModels()

    @Inject
    lateinit var storageManager: DownloadStorageManager

    private var autoFilledName: String = ""

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = SheetAddDownloadBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.dirText.text = currentDownloadDir()
        savedInstanceState?.let {
            binding.urlInput.setText(it.getString(KEY_URL))
            binding.fileNameInput.setText(it.getString(KEY_NAME))
            autoFilledName = it.getString(KEY_AUTO_NAME).orEmpty()
        }
        setupInputs()
        observe()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_URL, binding.urlInput.text?.toString().orEmpty())
        outState.putString(KEY_NAME, binding.fileNameInput.text?.toString().orEmpty())
        outState.putString(KEY_AUTO_NAME, autoFilledName)
    }

    private fun setupInputs() {
        binding.urlInput.doAfterTextChanged { text ->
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

        binding.probeButton.setOnClickListener { viewModel.probe(binding.urlInput.text?.toString().orEmpty()) }

        binding.advancedToggle.setOnClickListener {
            val show = !binding.advancedContainer.isVisible
            binding.advancedContainer.isVisible = show
        }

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
        binding.probeButton.isEnabled = !state.probing
        val result = state.probeResult
        if (result == null) {
            binding.sizeResultText.text = ""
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
        private const val KEY_URL = "key_url"
        private const val KEY_NAME = "key_name"
        private const val KEY_AUTO_NAME = "key_auto_name"
    }
}