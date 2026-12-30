package com.example.downloadmanager.util

import android.content.ClipboardManager
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

private val URL_REGEX = Regex("""https?://[^\s"'<>]+""")

/** 从任意文本中提取第一个 HTTP/HTTPS URL（去重后取首个）；无有效 URL 返回 null */
fun extractDownloadUrl(text: String?): String? = extractDownloadUrls(text).firstOrNull()

/**
 * 从任意文本中提取所有 HTTP/HTTPS URL：去重、保持出现顺序、清洗尾部常见标点。
 * 只识别 http/https 协议，忽略 ftp、纯域名等非下载地址。
 */
fun extractDownloadUrls(text: String?): List<String> {
    if (text.isNullOrBlank()) return emptyList()
    val result = ArrayList<String>()
    for (match in URL_REGEX.findAll(text)) {
        var url = match.value
        while (url.isNotEmpty() && url.last() in ".,;:!?)]}>\"'。，；！？）】》」』") {
            url = url.dropLast(1)
        }
        if (url.isNotEmpty() && url !in result) result.add(url)
    }
    return result
}

/**
 * 链接读取：仅在用户主动点击「添加」时读取一次剪贴板，不做后台轮询、不使用无障碍服务。
 * 主动读取不做历史去重，用户可重复下载同一 URL。
 */
@Singleton
class LinkCapture @Inject constructor(
    @ApplicationContext private val context: Context
) {

    /** 主动读取剪贴板中的第一个有效 URL；剪贴板为空或无有效 URL 时返回 null */
    fun readClipboardUrl(): String? {
        val text = runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
        }.getOrNull() ?: return null
        return extractDownloadUrl(text)
    }
}
