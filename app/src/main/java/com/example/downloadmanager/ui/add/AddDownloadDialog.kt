package com.example.downloadmanager.ui.add

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.core.view.WindowCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.downloadmanager.R
import com.example.downloadmanager.data.storage.DownloadStorageManager
import com.example.downloadmanager.databinding.DialogAddDownloadBinding
import com.example.downloadmanager.util.FileNameUtils
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 添加下载弹窗（居中卷轴，浅色日光 / 深色橡木两态）。
 * 结构：居中标题 + 关闭钮 + 花饰线 + 下载地址 / 文件名 / 保存路径 + 探测 / 高级设置折叠 / 取消 + 开始下载。
 * 只负责表单输入与真实探测结果展示，创建动作交给 [AddDownloadViewModel]。
 */
@AndroidEntryPoint
class AddDownloadDialog : DialogFragment() {

    private var _binding: DialogAddDownloadBinding? = null
    private val binding get() = _binding!!
    private val viewModel: AddDownloadViewModel by viewModels()

    @Inject
    lateinit var storageManager: DownloadStorageManager

    private var autoFilledName: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NORMAL, R.style.Theme_Alembic_Dialog)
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
        if (savedAuto != null) autoFilledName = savedAuto
        if (savedName != null) binding.fileNameInput.setText(savedName)

        val initialUrl = savedUrl ?: arguments?.getString(ARG_URL).orEmpty()
        if (savedUrl == null && initialUrl.isNotEmpty()) {
            binding.urlInput.setText(initialUrl)
            binding.urlInput.setSelection(initialUrl.length)
            if (binding.fileNameInput.text.isNullOrBlank()) {
                val inferred = FileNameUtils.inferFromUrl(initialUrl)
                autoFilledName = inferred
                binding.fileNameInput.setText(inferred)
                binding.fileNameInput.setSelection(inferred.length)
            }
            viewModel.probe(initialUrl)
        }
        setupInputs()
        observe()
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.let { window ->
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            // edge-to-edge 下关闭窗口级 fitInsets，避免 decor 被 IME/系统栏撑满
            WindowCompat.setDecorFitsSystemWindows(window, false)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                val lp = window.attributes
                lp.fitInsetsTypes = 0
                lp.fitInsetsSides = 0
                window.attributes = lp
            }
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN)
            val dm = resources.displayMetrics
            window.setGravity(Gravity.CENTER)
            window.setLayout((dm.widthPixels * 0.92f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
            window.decorView.setPadding(0, 0, 0, 0)
            (window.findViewById<View>(android.R.id.content) as? ViewGroup)?.setPadding(0, 0, 0, 0)
            _binding?.root?.minimumHeight = 0
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_URL, binding.urlInput.text?.toString().orEmpty())
        outState.putString(KEY_NAME, binding.fileNameInput.text?.toString().orEmpty())
        outState.putString(KEY_AUTO_NAME, autoFilledName)
    }

    private fun setupInputs() {
        binding.closeButton.setOnClickListener { dismiss() }
        binding.cancelButton.setOnClickListener { dismiss() }

        // 输入自动推断文件名 + 防抖探测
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

        // 手动探测：立即执行
        binding.probeButton.setOnClickListener {
            viewModel.probe(binding.urlInput.text?.toString().orEmpty())
        }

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
        binding.probeButton.alpha = if (state.probing) 0.5f else 1f
        val result = state.probeResult
        if (result == null) {
            binding.sizeResultText.text = when {
                state.probing -> getString(R.string.probe_running)
                binding.urlInput.text.isNullOrBlank() -> ""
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
        private const val KEY_URL = "key_url"
        private const val KEY_NAME = "key_name"
        private const val KEY_AUTO_NAME = "key_auto_name"
        const val TAG = "AddDownloadDialog"

        fun newInstance(url: String?): AddDownloadDialog = AddDownloadDialog().apply {
            if (!url.isNullOrBlank()) {
                arguments = Bundle().apply { putString(ARG_URL, url) }
            }
        }

        private const val ARG_URL = "arg_url"
    }
}
