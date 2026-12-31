package com.example.downloadmanager.ui.common

import android.content.res.Configuration
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge

/**
 * 工坊式沉浸系统栏。
 *
 * 深色模式（深橡木背景）使用浅色图标；浅色模式（深羊皮纸背景）使用深色图标。
 * 按应用自身的夜间模式（而非系统设置）决定，避免「应用浅色 + 系统深色」时图标不可见。
 */
fun ComponentActivity.enableWorkshopEdgeToEdge() {
    val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    if (night) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
    } else {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
    }
}
