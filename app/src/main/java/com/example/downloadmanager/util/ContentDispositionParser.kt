package com.example.downloadmanager.util

import java.net.URLDecoder

/**
 * Content-Disposition 文件名解析（纯 JVM，可单元测试）。
 *
 * 优先级：`filename*`（RFC 5987/6266 扩展，支持 UTF-8 编码）> `filename`。
 * 只做解码与清洗，不直接信任服务端给出的路径（路径穿越风险由 [FileNameUtils.sanitize] 处理）。
 */
object ContentDispositionParser {

    /** 从 Content-Disposition 头中解析文件名；无有效文件名时返回 null */
    fun parseFilename(header: String?): String? {
        val raw = header?.trim() ?: return null
        if (raw.isBlank()) return null

        // 1) filename*=... （RFC 5987 扩展名，优先）
        val star = REGEX_FILENAME_STAR.find(raw)
        if (star != null) {
            val value = star.groupValues[1].trim().trim('"')
            decodeExtValue(value)?.let { return it }
        }

        // 2) filename="..." 或 filename=...
        val plain = REGEX_FILENAME.find(raw)
        if (plain != null) {
            val quoted = plain.groupValues.getOrNull(1).orEmpty()
            val unquoted = plain.groupValues.getOrNull(2).orEmpty()
            val value = (quoted.ifBlank { unquoted }).trim().trim('"')
            if (value.isNotBlank()) return value
        }
        return null
    }

    /**
     * 解码 RFC 5987 扩展值：`UTF-8''percent%20encoded` 或纯 percent 编码。
     * 支持 UTF-8 / ISO-8859-1；解码失败时回退原始串。
     */
    private fun decodeExtValue(value: String): String? {
        if (value.isEmpty()) return null
        val hasCharset = value.contains("'")
        val charsetPart = value.substringBefore("'", "")
        val encoded = if (hasCharset) value.substringAfterLast("'", value) else value
        val charset = if (hasCharset && charsetPart.isNotEmpty()) charsetPart else "UTF-8"
        return try {
            val decoded = URLDecoder.decode(encoded.replace("+", "%2B"), charset)
            if (decoded.isNotBlank()) decoded else null
        } catch (_: Exception) {
            try {
                val decoded = URLDecoder.decode(encoded.replace("+", "%2B"), "UTF-8")
                if (decoded.isNotBlank()) decoded else null
            } catch (_: Exception) {
                null
            }
        }
    }

    private val REGEX_FILENAME_STAR =
        Regex("""filename\*\s*=\s*([^;]+)""", RegexOption.IGNORE_CASE)

    private val REGEX_FILENAME =
        Regex("""filename\s*=\s*(?:"([^"]*)"|([^;\s]+))""", RegexOption.IGNORE_CASE)
}
