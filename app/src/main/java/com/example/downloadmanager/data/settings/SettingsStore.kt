package com.example.downloadmanager.data.settings

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** 主题模式 */
enum class ThemeMode(val delegateMode: Int) {
    SYSTEM(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM),
    LIGHT(AppCompatDelegate.MODE_NIGHT_NO),
    DARK(AppCompatDelegate.MODE_NIGHT_YES)
}

/** 应用设置（持久化于 SharedPreferences） */
data class Settings(
    val maxConcurrentTasks: Int = 2,
    val maxConnections: Int = 8,
    val minSplitSizeMB: Int = 8,
    val adaptiveScheduling: Boolean = true,
    val maxDownloadSpeedBytesPerSecond: Long = 0L,
    val downloadDir: String = "",
    /** SAF 自定义目录的 content:// Uri（空表示使用默认公共目录 Download/MyDownloader/） */
    val downloadDirUri: String = "",
    val wifiOnly: Boolean = false,
    val notifyOnComplete: Boolean = true,
    val notifyOnFailure: Boolean = true,
    /** true = 强制单连接下载（跳过自动多连接分段） */
    val forceSingleConnection: Boolean = false,
    /** 下载完成后按类型自动分类到子目录（仅公共目录） */
    val autoClassify: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM
)

/**
 * 设置存储。TODO-分段引擎：maxConnections / minSplitSize / adaptiveScheduling 目前仅供后续分段下载引擎使用，
 * 当前单连接引擎不读取它们；UI 里会如实标注为「暂未生效」。
 */
@Singleton
class SettingsStore @Inject constructor(
    @ApplicationContext context: Context
) {

    private val prefs = context.getSharedPreferences("download_settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<Settings> = _state.asStateFlow()

    fun settings(): Settings = _state.value

    fun setMaxConcurrentTasks(value: Int) = update { it.copy(maxConcurrentTasks = value.coerceIn(1, 16)) }
    fun setMaxConnections(value: Int) = update { it.copy(maxConnections = value.coerceIn(1, 16)) }
    fun setMinSplitSizeMB(value: Int) = update { it.copy(minSplitSizeMB = value.coerceIn(4, 64)) }
    fun setAdaptiveScheduling(value: Boolean) = update { it.copy(adaptiveScheduling = value) }
    fun setMaxDownloadSpeedBytesPerSecond(value: Long) = update { it.copy(maxDownloadSpeedBytesPerSecond = value.coerceAtLeast(0L)) }
    fun setDownloadDir(value: String) = update { it.copy(downloadDir = value) }
    fun setDownloadDirUri(value: String) = update { it.copy(downloadDirUri = value) }
    fun setWifiOnly(value: Boolean) = update { it.copy(wifiOnly = value) }
    fun setNotifyOnComplete(value: Boolean) = update { it.copy(notifyOnComplete = value) }
    fun setNotifyOnFailure(value: Boolean) = update { it.copy(notifyOnFailure = value) }
    fun setForceSingleConnection(value: Boolean) = update { it.copy(forceSingleConnection = value) }
    fun setAutoClassify(value: Boolean) = update { it.copy(autoClassify = value) }
    fun setThemeMode(value: ThemeMode) = update { it.copy(themeMode = value) }

    private fun update(transform: (Settings) -> Settings) {
        val next = transform(_state.value)
        _state.value = next
        prefs.edit()
            .putInt("maxConcurrentTasks", next.maxConcurrentTasks)
            .putInt("maxConnections", next.maxConnections)
            .putInt("minSplitSizeMB", next.minSplitSizeMB)
            .putBoolean("adaptiveScheduling", next.adaptiveScheduling)
            .putLong("maxDownloadSpeedBytesPerSecond", next.maxDownloadSpeedBytesPerSecond)
            .putString("downloadDir", next.downloadDir)
            .putString("downloadDirUri", next.downloadDirUri)
            .putBoolean("wifiOnly", next.wifiOnly)
            .putBoolean("notifyOnComplete", next.notifyOnComplete)
            .putBoolean("notifyOnFailure", next.notifyOnFailure)
            .putBoolean("forceSingleConnection", next.forceSingleConnection)
            .putBoolean("autoClassify", next.autoClassify)
            .putString("themeMode", next.themeMode.name)
            .apply()
    }

    private fun load(): Settings = Settings(
        maxConcurrentTasks = prefs.getInt("maxConcurrentTasks", 2).coerceIn(1, 16),
        maxConnections = prefs.getInt("maxConnections", 8).coerceIn(1, 16),
        minSplitSizeMB = prefs.getInt("minSplitSizeMB", 8),
        adaptiveScheduling = prefs.getBoolean("adaptiveScheduling", true),
        maxDownloadSpeedBytesPerSecond = prefs.getLong("maxDownloadSpeedBytesPerSecond", 0L),
        downloadDir = prefs.getString("downloadDir", "") ?: "",
        downloadDirUri = prefs.getString("downloadDirUri", "") ?: "",
        wifiOnly = prefs.getBoolean("wifiOnly", false),
        notifyOnComplete = prefs.getBoolean("notifyOnComplete", true),
        notifyOnFailure = prefs.getBoolean("notifyOnFailure", true),
        forceSingleConnection = prefs.getBoolean("forceSingleConnection", false),
        autoClassify = prefs.getBoolean("autoClassify", false),
        themeMode = runCatching { ThemeMode.valueOf(prefs.getString("themeMode", "SYSTEM") ?: "SYSTEM") }
            .getOrDefault(ThemeMode.SYSTEM)
    )
}