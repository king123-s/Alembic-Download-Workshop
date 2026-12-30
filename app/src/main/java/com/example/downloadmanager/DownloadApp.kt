package com.example.downloadmanager

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.example.downloadmanager.data.settings.SettingsStore
import com.example.downloadmanager.notification.DownloadNotificationManager
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

/**
 * Application 入口：
 * - @HiltAndroidApp 生成 Hilt 组件；
 * - 应用启动时按用户设置应用深浅色主题；
 * - 实现 Configuration.Provider 提供带 [HiltWorkerFactory] 的 WorkManager 配置，
 *   使 @HiltWorker 标注的 DownloadWorker 可以由 Hilt 创建（Manifest 中已关闭默认初始化器）。
 */
@HiltAndroidApp
class DownloadApp : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var settingsStore: SettingsStore

    @Inject
    lateinit var notificationManager: DownloadNotificationManager

    override fun onCreate() {
        super.onCreate()
        AppCompatDelegate.setDefaultNightMode(settingsStore.settings().themeMode.delegateMode)
        notificationManager.start()
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()
}
