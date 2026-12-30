package com.example.downloadmanager.data.network

/** 解析后的 Content-Range，例如 "bytes 200-1000/1234" → start=200, end=1000, total=1234 */
data class ContentRange(val start: Long?, val end: Long?, val total: Long?)

object ContentRangeParser {

    private val RANGE_REGEX = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE)
    private val UNSATISFIED_REGEX = Regex("""bytes\s+\*\s*/(\d+)""", RegexOption.IGNORE_CASE)

    /** 解析 206 响应的 Content-Range；格式不合法返回 null，total 为 "*" 时 total 字段为 null */
    fun parse(header: String?): ContentRange? {
        val raw = header?.trim() ?: return null
        val match = RANGE_REGEX.matchEntire(raw) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        val total = match.groupValues[3].let { if (it == "*") null else it.toLongOrNull() }
        return ContentRange(start, end, total)
    }

    /** 解析 416 响应的 Content-Range（"bytes * /1234"）得到文件总长度 */
    fun parseUnsatisfiedTotal(header: String?): Long? {
        val raw = header?.trim() ?: return null
        val match = UNSATISFIED_REGEX.matchEntire(raw) ?: return null
        return match.groupValues[1].toLongOrNull()
    }
}
