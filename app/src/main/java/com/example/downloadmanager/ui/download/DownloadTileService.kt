package com.example.downloadmanager.ui.download

import android.content.Intent
import android.service.quicksettings.TileService

/**
 * Quick Settings 磁贴：点击后打开统一下载添加入口（手动输入界面）。
 *
 * 不在后台擅自读取剪贴板，只打开界面由用户主动粘贴或输入链接。
 */
class DownloadTileService : TileService() {

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, DownloadActivity::class.java)
            .putExtra(DownloadActivity.EXTRA_OPEN_ADD, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivityAndCollapse(intent)
    }
}
