package com.example.downloadmanager.ui.settings

import androidx.lifecycle.ViewModel
import com.example.downloadmanager.data.settings.Settings
import com.example.downloadmanager.data.settings.SettingsStore
import com.example.downloadmanager.data.settings.ThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsStore: SettingsStore
) : ViewModel() {

    val settings: StateFlow<Settings> = settingsStore.state

    fun setMaxConcurrentTasks(value: Int) = settingsStore.setMaxConcurrentTasks(value)
    fun setMaxConnections(value: Int) = settingsStore.setMaxConnections(value)
    fun setMinSplitSizeMB(value: Int) = settingsStore.setMinSplitSizeMB(value)
    fun setAdaptiveScheduling(value: Boolean) = settingsStore.setAdaptiveScheduling(value)
    fun setWifiOnly(value: Boolean) = settingsStore.setWifiOnly(value)
    fun setNotifyOnComplete(value: Boolean) = settingsStore.setNotifyOnComplete(value)
    fun setNotifyOnFailure(value: Boolean) = settingsStore.setNotifyOnFailure(value)
    fun setForceSingleConnection(value: Boolean) = settingsStore.setForceSingleConnection(value)
    fun setAutoClassify(value: Boolean) = settingsStore.setAutoClassify(value)
    fun setMaxDownloadSpeedBytesPerSecond(value: Long) = settingsStore.setMaxDownloadSpeedBytesPerSecond(value)
    fun setThemeMode(value: ThemeMode) = settingsStore.setThemeMode(value)
    fun setDownloadDirUri(value: String) = settingsStore.setDownloadDirUri(value)
    fun resetDownloadDir() = settingsStore.setDownloadDirUri("")
}