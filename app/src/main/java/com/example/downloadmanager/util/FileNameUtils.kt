package com.example.downloadmanager.util

import java.io.File
import java.net.URLDecoder
import java.util.Locale

/**
 * 文件命名工具（纯 JVM，无 Android 依赖，可单元测试）。
 *
 * 命名规则：
 * - 未完成文件（临时文件）= `<最终文件名>.part`，只有下载完整后才重命名为最终文件名；
 * - 最终文件名在"创建任务"时就确定了唯一性（同时考虑数据库已有任务与磁盘文件），避免同名冲突；
 * - 所有用户输入/URL 推断出的文件名都会做路径穿越与非法字符清洗。
 */
object FileNameUtils {

    private const val DEFAULT_NAME = "download.bin"
    private const val MAX_NAME_LENGTH = 120

    private val ILLEGAL_CHARS = Regex("""[\\/:*?"<>|\u0000-\u001F]""")

    /**
     * 根据用户输入或 URL 推断出基础文件名（已清洗，保证非空、合法）。
     *
     * @param rawFileName 用户输入的文件名，可为空
     * @param url         下载地址
     */
    fun resolveBaseName(rawFileName: String?, url: String): String {
        val input = rawFileName?.trim().orEmpty()
        val candidate = if (input.isNotEmpty()) input else inferFromUrl(url)
        return sanitize(candidate)
    }

    /**
     * 统一文件名解析（探测阶段与实际下载阶段一致）：
     * 用户显式输入 > Content-Disposition 服务端建议名 > 最终/原始 URL 推断名 > 兜底名。
     */
    fun resolveName(userInput: String?, serverSuggested: String?, url: String): String {
        val explicit = userInput?.trim().orEmpty()
        if (explicit.isNotEmpty()) return sanitize(explicit)
        val suggested = serverSuggested?.trim().orEmpty()
        if (suggested.isNotEmpty()) return sanitize(suggested)
        return sanitize(inferFromUrl(url))
    }

    /** 从 URL 路径最后一段推断文件名；无法推断时返回 "download.bin" */
    fun inferFromUrl(url: String): String {
        val withoutFragment = url.substringBefore('#').substringBefore('?')
        // 跳过 "scheme://host" 部分，只取路径；没有路径（如 https://example.com/）时回退默认名
        val afterAuthority = withoutFragment.substringAfter("://", missingDelimiterValue = withoutFragment)
        val path = afterAuthority.substringAfter('/', missingDelimiterValue = "").trimEnd('/')
        val lastSegment = path.substringAfterLast('/')
        if (lastSegment.isBlank()) return DEFAULT_NAME
        val decoded = try {
            // 路径中的 '+' 是字面量，不是空格，先转义再解码
            URLDecoder.decode(lastSegment.replace("+", "%2B"), "UTF-8")
        } catch (e: Exception) {
            lastSegment
        }
        return sanitize(decoded)
    }

    /** 清洗文件名：去掉路径部分、替换非法字符、去掉首尾空格与点、限制长度；结果为空则回退默认名 */
    fun sanitize(name: String): String {
        val base = name.substringAfterLast('/').substringAfterLast('\\')
        var cleaned = ILLEGAL_CHARS.replace(base, "_").trim().trim('.')
        if (cleaned.isEmpty()) return DEFAULT_NAME
        if (cleaned.length > MAX_NAME_LENGTH) {
            val (stem, ext) = splitExtension(cleaned)
            cleaned = if (ext.isEmpty()) {
                stem.take(MAX_NAME_LENGTH)
            } else {
                stem.take(MAX_NAME_LENGTH - ext.length - 1) + "." + ext
            }
        }
        return cleaned.ifBlank { DEFAULT_NAME }
    }

    /**
     * 在目标目录中分配一个不冲突的文件名：
     * 同时避开数据库已占用名（reservedNames）、已存在的最终文件以及已存在的 `.part` 临时文件。
     * 冲突时依次尝试 `name (1).ext`、`name (2).ext` ...
     */
    fun resolveUniqueName(dir: File, baseName: String, reservedNames: Set<String>): String {
        fun taken(name: String): Boolean =
            name in reservedNames || File(dir, name).exists() || File(dir, "$name.part").exists()

        if (!taken(baseName)) return baseName

        val (stem, ext) = splitExtension(baseName)
        var index = 1
        while (true) {
            val candidate = if (ext.isEmpty()) "$stem ($index)" else "$stem ($index).$ext"
            if (!taken(candidate)) return candidate
            index++
        }
    }

    /** 拆分扩展名："a.tar.gz" → ("a.tar", "gz")；".hidden" / "noext" → (原名, "") */
    fun splitExtension(name: String): Pair<String, String> {
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.length - 1) return name to ""
        return name.substring(0, dot) to name.substring(dot + 1)
    }

    /** 字节数格式化："0 B" / "512 B" / "1.50 KB" / "2.00 MB" / "105 MB" */
    fun formatBytes(bytes: Long): String {
        if (bytes < 0) return "未知"
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble() / 1024.0
        var index = 0
        while (value >= 1024.0 && index < units.size - 1) {
            value /= 1024.0
            index++
        }
        val pattern = if (value >= 100.0) "%.0f %s" else "%.2f %s"
        return String.format(Locale.US, pattern, value, units[index])
    }

    /** 速度格式化：字节/秒 → "1.50 MB/s"；<= 0 返回空字符串 */
    fun formatSpeed(bytesPerSecond: Long): String {
        if (bytesPerSecond <= 0L) return ""
        return formatBytes(bytesPerSecond) + "/s"
    }

    /** 进度文本："已下载 / 总大小" */
    fun formatSizeProgress(downloadedBytes: Long, totalBytes: Long): String {
        val downloaded = formatBytes(downloadedBytes)
        return if (totalBytes > 0L) "$downloaded / ${formatBytes(totalBytes)}" else "$downloaded / 未知大小"
    }
}
