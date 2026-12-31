package com.example.downloadmanager.ui.settings

import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.downloadmanager.R
import com.example.downloadmanager.data.settings.Settings
import com.example.downloadmanager.data.settings.ThemeMode
import com.example.downloadmanager.data.storage.DownloadStorageManager
import com.example.downloadmanager.databinding.FragmentSettingsBinding
import com.example.downloadmanager.ui.common.notice
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 设置页：任务并发数、存储目录（公共目录 / SAF 自定义目录）、Wi-Fi 限制、主题等。
 */
@AndroidEntryPoint
class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!
    private val viewModel: SettingsViewModel by viewModels()

    @Inject
    lateinit var storageManager: DownloadStorageManager

    private val dirPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            persistSafUri(uri)
        }
        // 用户取消选择时不修改原设置
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.dirValue.text = storageManager.displayName()
        setupListeners()
        observe()
    }

    private fun setupListeners() {
        binding.maxTasksSlider.addOnChangeListener { _, value, fromUser ->
            val v = value.toInt()
            binding.maxTasksValue.text = v.toString()
            if (fromUser) viewModel.setMaxConcurrentTasks(v)
        }
        binding.maxConnSlider.addOnChangeListener { _, value, fromUser ->
            val v = value.toInt()
            binding.maxConnValue.text = v.toString()
            if (fromUser) viewModel.setMaxConnections(v)
        }

        binding.minSplitStepper.setOnMinusClickListener {
            viewModel.setMinSplitSizeMB(viewModel.settings.value.minSplitSizeMB - 4)
        }
        binding.minSplitStepper.setOnPlusClickListener {
            viewModel.setMinSplitSizeMB(viewModel.settings.value.minSplitSizeMB + 4)
        }

        binding.adaptiveSwitch.setOnCheckedChangeListener { _, checked -> viewModel.setAdaptiveScheduling(checked) }

        binding.radioAuto.setOnClickListener { viewModel.setForceSingleConnection(false) }
        binding.radioSingle.setOnClickListener { viewModel.setForceSingleConnection(true) }

        binding.speedStepper.setOnMinusClickListener {
            val mb = viewModel.settings.value.maxDownloadSpeedBytesPerSecond / (1024L * 1024L)
            viewModel.setMaxDownloadSpeedBytesPerSecond((mb - 1).coerceAtLeast(0L) * 1024L * 1024L)
        }
        binding.speedStepper.setOnPlusClickListener {
            val mb = viewModel.settings.value.maxDownloadSpeedBytesPerSecond / (1024L * 1024L)
            viewModel.setMaxDownloadSpeedBytesPerSecond((mb + 1).coerceAtMost(100L) * 1024L * 1024L)
        }

        binding.wifiSwitch.setOnCheckedChangeListener { _, checked -> viewModel.setWifiOnly(checked) }
        binding.notifySwitch.setOnCheckedChangeListener { _, checked -> viewModel.setNotifyOnComplete(checked) }
        binding.notifyFailureSwitch.setOnCheckedChangeListener { _, checked -> viewModel.setNotifyOnFailure(checked) }
        binding.autoClassifySwitch.setOnCheckedChangeListener { _, checked -> viewModel.setAutoClassify(checked) }

        binding.chooseDirButton.setOnClickListener {
            try {
                dirPicker.launch(null)
            } catch (_: Exception) {
                toast(R.string.saf_dir_error)
            }
        }
        binding.resetDirButton.setOnClickListener {
            viewModel.resetDownloadDir()
            binding.dirValue.text = storageManager.publicDownloadDir().absolutePath
            toast(R.string.saf_dir_reset)
        }

        binding.radioSystem.setOnClickListener { chooseTheme(ThemeMode.SYSTEM) }
        binding.radioLight.setOnClickListener { chooseTheme(ThemeMode.LIGHT) }
        binding.radioDark.setOnClickListener { chooseTheme(ThemeMode.DARK) }
        binding.themeSystemCard.setOnClickListener { binding.radioSystem.performClick() }
        binding.themeLightCard.setOnClickListener { binding.radioLight.performClick() }
        binding.themeDarkCard.setOnClickListener { binding.radioDark.performClick() }
    }

    private fun persistSafUri(uri: Uri) {
        // 持久化读/写授权，保证 App 重启后仍可访问
        val flags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
            android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            requireContext().contentResolver.takePersistableUriPermission(uri, flags)
            viewModel.setDownloadDirUri(uri.toString())
            binding.dirValue.text = storageManager.displayName()
            toast(R.string.saf_dir_selected)
        } catch (_: Exception) {
            toast(R.string.saf_dir_error)
        }
    }

    private fun chooseTheme(mode: ThemeMode) {
        renderThemeSelection(mode)
        viewModel.setThemeMode(mode)
        AppCompatDelegate.setDefaultNightMode(mode.delegateMode)
    }

    private fun observe() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.settings.collect { render(it) }
            }
        }
    }

    private fun render(s: Settings) {
        binding.maxTasksValue.text = s.maxConcurrentTasks.toString()
        binding.maxConnValue.text = s.maxConnections.toString()
        if (binding.maxTasksSlider.value != s.maxConcurrentTasks.toFloat()) {
            binding.maxTasksSlider.setValue(s.maxConcurrentTasks.toFloat())
        }
        if (binding.maxConnSlider.value != s.maxConnections.toFloat()) {
            binding.maxConnSlider.setValue(s.maxConnections.toFloat())
        }
        binding.minSplitStepper.valueText = "${s.minSplitSizeMB} MiB"
        binding.adaptiveSwitch.isChecked = s.adaptiveScheduling
        binding.wifiSwitch.isChecked = s.wifiOnly
        binding.notifySwitch.isChecked = s.notifyOnComplete
        binding.notifyFailureSwitch.isChecked = s.notifyOnFailure
        binding.autoClassifySwitch.isChecked = s.autoClassify

        binding.radioAuto.isChecked = !s.forceSingleConnection
        binding.radioSingle.isChecked = s.forceSingleConnection

        val mb = s.maxDownloadSpeedBytesPerSecond / (1024L * 1024L)
        binding.speedStepper.valueText = if (mb <= 0L) getString(R.string.speed_unlimited) else "$mb MB/s"

        renderThemeSelection(s.themeMode)
    }

    private fun renderThemeSelection(mode: ThemeMode) {
        val useSystem = mode == ThemeMode.SYSTEM
        val useLight = mode == ThemeMode.LIGHT
        val useDark = mode == ThemeMode.DARK
        binding.radioSystem.isChecked = useSystem
        binding.radioLight.isChecked = useLight
        binding.radioDark.isChecked = useDark
        renderThemeChoice(binding.themeSystemCard, binding.themeSystemStamp, useSystem)
        renderThemeChoice(binding.themeLightCard, binding.themeLightStamp, useLight)
        renderThemeChoice(binding.themeDarkCard, binding.themeDarkStamp, useDark)
    }

    private fun renderThemeChoice(card: View, selectedSeal: View, selected: Boolean) {
        card.setBackgroundResource(
            if (selected) R.drawable.bg_theme_choice_selected else R.drawable.bg_theme_choice
        )
        card.isSelected = selected
        selectedSeal.isVisible = selected
    }

    private fun toast(resId: Int) {
        binding.root.notice(getString(resId))
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
