package com.example.downloadmanager.ui.download

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import com.example.downloadmanager.R
import com.example.downloadmanager.databinding.ActivityDownloadBinding
import com.example.downloadmanager.domain.repository.CreateTaskResult
import com.example.downloadmanager.domain.repository.DownloadRepository
import com.example.downloadmanager.ui.add.AddDownloadBottomSheet
import com.example.downloadmanager.ui.confirm.DownloadConfirmDialog
import com.example.downloadmanager.ui.home.DownloadHomeFragment
import com.example.downloadmanager.ui.settings.SettingsFragment
import com.example.downloadmanager.ui.stats.StatsFragment
import com.example.downloadmanager.util.extractDownloadUrl
import com.example.downloadmanager.util.extractDownloadUrls
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 应用主壳：底部导航（下载 / 统计 / 设置）。
 * 「添加」由下载页的 FAB 触发（主动读取剪贴板 → 预填确认弹窗或打开手动输入）。
 *
 * 同时承担外部链接接管：
 * - ACTION_VIEW（http/https）→ 校验后进入下载确认弹窗；
 * - ACTION_SEND（text/plain）→ 提取单个 URL → 下载确认弹窗；
 * - ACTION_SEND_MULTIPLE（text/plain）→ 提取多个 URL → 多链接确认，逐个创建任务。
 * 所有入口最终都复用 DownloadConfirmDialog / AddDownloadBottomSheet → AddDownloadViewModel → Repository.createTask。
 */
@AndroidEntryPoint
class DownloadActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDownloadBinding
    private var currentTab: Int = R.id.nav_home

    @Inject
    lateinit var repository: DownloadRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityDownloadBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applyWindowInsets()

        requestNotificationPermissionIfNeeded()
        requestLegacyStoragePermissionIfNeeded()

        // 恢复上次选中的底部导航 Tab（旋转/重建后保持）
        currentTab = savedInstanceState?.getInt(KEY_CURRENT_TAB) ?: R.id.nav_home
        binding.navView.selectedItemId = currentTab

        if (savedInstanceState == null) {
            showFragment(DownloadHomeFragment())
        }

        binding.navView.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_home -> {
                    currentTab = R.id.nav_home
                    showFragment(DownloadHomeFragment())
                    true
                }
                R.id.nav_stats -> {
                    currentTab = R.id.nav_stats
                    showFragment(StatsFragment())
                    true
                }
                R.id.nav_settings -> {
                    currentTab = R.id.nav_settings
                    showFragment(SettingsFragment())
                    true
                }
                else -> false
            }
        }

        // 仅在首次创建时处理外部 Intent，重建（旋转）时不重复弹窗
        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }
    }

    override fun onResume() {
        super.onResume()
        // 磁贴 / 快捷方式请求打开添加界面
        if (intent.getBooleanExtra(EXTRA_OPEN_ADD, false)) {
            intent.removeExtra(EXTRA_OPEN_ADD)
            showAddSheet()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_CURRENT_TAB, currentTab)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    // ---------------------------------------------------------------------------------------------
    // 外部 Intent 分发
    // ---------------------------------------------------------------------------------------------

    private fun handleIncomingIntent(intent: Intent?) {
        intent ?: return
        when (intent.action) {
            Intent.ACTION_VIEW -> handleViewIntent(intent)
            Intent.ACTION_SEND -> handleSendIntent(intent)
            Intent.ACTION_SEND_MULTIPLE -> handleSendMultipleIntent(intent)
        }
    }

    /** ACTION_VIEW：读取 Intent.data，校验 http/https 后进入确认弹窗 */
    private fun handleViewIntent(intent: Intent) {
        val data = intent.data ?: return
        val url = data.toString()
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            Toast.makeText(this, R.string.invalid_url, Toast.LENGTH_SHORT).show()
            return
        }
        promptDownload(url)
    }

    /** ACTION_SEND：从分享文本提取单个 URL，交给确认弹窗 */
    private fun handleSendIntent(intent: Intent) {
        if (intent.type != "text/plain") return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
        val url = extractDownloadUrl(text)
        if (url == null) {
            Toast.makeText(this, R.string.no_download_link, Toast.LENGTH_SHORT).show()
            return
        }
        promptDownload(url)
    }

    /** ACTION_SEND_MULTIPLE：提取多个 URL（文本优先，其次 http/https 的 URI 列表），逐个创建任务 */
    private fun handleSendMultipleIntent(intent: Intent) {
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
        val urls = if (!text.isNullOrBlank()) {
            extractDownloadUrls(text)
        } else {
            @Suppress("DEPRECATION")
            val streams: List<Uri>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
            }
            streams.orEmpty().mapNotNull { uri ->
                uri.toString().takeIf { it.startsWith("http://") || it.startsWith("https://") }
            }.distinct()
        }
        if (urls.isEmpty()) {
            Toast.makeText(this, R.string.no_download_link, Toast.LENGTH_SHORT).show()
            return
        }
        confirmMultipleDownloads(urls)
    }

    private fun promptDownload(url: String) {
        // 已有确认弹窗打开时替换为新链接，不静默丢弃
        (supportFragmentManager.findFragmentByTag(DownloadConfirmDialog.TAG) as? DialogFragment)
            ?.dismissAllowingStateLoss()
        DownloadConfirmDialog.newInstance(url).show(supportFragmentManager, DownloadConfirmDialog.TAG)
    }

    // ---------------------------------------------------------------------------------------------
    // 多链接确认
    // ---------------------------------------------------------------------------------------------

    private fun confirmMultipleDownloads(urls: List<String>) {
        val preview = urls.take(5).joinToString("\n")
        val extra = if (urls.size > 5) "\n${getString(R.string.multiple_links_more, urls.size)}" else ""
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.multiple_links_title, urls.size))
            .setMessage(preview + extra)
            .setPositiveButton(R.string.action_add) { _, _ -> launchMultiple(urls) }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun launchMultiple(urls: List<String>) {
        lifecycleScope.launch {
            var success = 0
            var failed = 0
            for (url in urls) {
                when (repository.createTask(url, null)) {
                    is CreateTaskResult.Success -> success++
                    else -> failed++
                }
            }
            Toast.makeText(
                this@DownloadActivity,
                getString(R.string.batch_result_summary, success, failed),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    // ---------------------------------------------------------------------------------------------

    private fun applyWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.fragmentContainer) { view, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.systemBars()).top
            view.setPadding(0, top, 0, 0)
            insets
        }
    }

    /** Android 13+ 通知权限：拒绝时前台通知不可见，但下载仍会继续（WorkManager 前台执行不因此崩溃） */
    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
            == PackageManager.PERMISSION_GRANTED
        ) return
        ActivityCompat.requestPermissions(
            this,
            arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
            REQ_NOTIFICATION
        )
    }

    /** Android 9 及以下：写入公共下载目录前需要 WRITE_EXTERNAL_STORAGE（Android 10+ 已由 Scoped Storage 替代） */
    private fun requestLegacyStoragePermissionIfNeeded() {
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.P) return
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
            == PackageManager.PERMISSION_GRANTED
        ) return
        ActivityCompat.requestPermissions(
            this,
            arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE),
            REQ_LEGACY_STORAGE
        )
    }

    private fun showFragment(fragment: Fragment) {
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragmentContainer, fragment)
            .commit()
    }

    /** 磁贴 / 快捷方式入口：打开手动添加界面（不读取剪贴板） */
    private fun showAddSheet() {
        supportFragmentManager.findFragmentByTag(AddDownloadBottomSheet::class.java.simpleName)?.let { return }
        AddDownloadBottomSheet()
            .show(supportFragmentManager, AddDownloadBottomSheet::class.java.simpleName)
    }

    companion object {
        private const val KEY_CURRENT_TAB = "key_current_tab"
        private const val REQ_NOTIFICATION = 2001
        private const val REQ_LEGACY_STORAGE = 2002
        const val EXTRA_OPEN_ADD = "extra_open_add"
    }
}
