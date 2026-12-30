package com.example.downloadmanager.data.disk

import java.io.File
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** 磁盘空间不足异常：携带可用空间与所需空间，供错误提示与后续 UI 展示。 */
class DiskSpaceException(
    val availableBytes: Long,
    val requiredBytes: Long = -1L
) : IOException(
    if (requiredBytes >= 0L) {
        "磁盘空间不足：需要 ${DiskSpaceChecker.formatBytes(requiredBytes)}，可用 ${DiskSpaceChecker.formatBytes(availableBytes)}"
    } else {
        "磁盘空间不足：可用 ${DiskSpaceChecker.formatBytes(availableBytes)}"
    }
)

/**
 * 轻量磁盘空间检查组件。
 *
 * - 下载前/恢复前做剩余空间预检查；
 * - 下载中识别「磁盘已满」类 IOException（ENOSPC / No space left on device）；
 * - 不做虚假的物理空间保证：逻辑文件长度扩展不等于物理磁盘已预留。
 */
@Singleton
class DiskSpaceChecker @Inject constructor() {

    /** 目标目录所在分区的可用字节数（目录为 null 时视为 0） */
    fun availableBytes(dir: File?): Long =
        if (dir == null) 0L else runCatching { dir.usableSpace }.getOrDefault(0L)

    /** 剩余所需空间 + 固定安全余量 + 1% 比例余量 */
    fun requiredWithMargin(requiredBytes: Long): Long =
        requiredBytes + SAFETY_MARGIN_BYTES + (requiredBytes / 100)

    fun hasEnough(dir: File?, requiredBytes: Long): Boolean =
        availableBytes(dir) >= requiredWithMargin(requiredBytes)

    /** 空间不足时抛出 [DiskSpaceException]，否则正常返回 */
    fun ensureAvailable(dir: File?, requiredBytes: Long) {
        val need = requiredWithMargin(requiredBytes)
        val avail = availableBytes(dir)
        if (avail < need) throw DiskSpaceException(avail, need)
    }

    companion object {
        /** 固定安全余量 */
        const val SAFETY_MARGIN_BYTES = 16L * 1024 * 1024

        /** 未知大小时，下载过程中的低水位阈值 */
        const val MIN_RESERVE_BYTES = 8L * 1024 * 1024

        /** 判断异常链是否属于「磁盘已满」类错误（不把所有 IOException 都误判为磁盘不足） */
        fun isDiskFull(t: Throwable): Boolean {
            var cur: Throwable? = t
            while (cur != null) {
                val m = cur.message?.lowercase(Locale.US) ?: ""
                if (m.contains("no space left") ||
                    m.contains("enospc") ||
                    m.contains("not enough space") ||
                    m.contains("disk full")
                ) return true
                cur = cur.cause
            }
            return false
        }

        fun formatBytes(bytes: Long): String {
            if (bytes < 0L) return "未知"
            var value = bytes.toDouble()
            var unit = 0
            val units = arrayOf("B", "KB", "MB", "GB", "TB")
            while (value >= 1024.0 && unit < units.size - 1) {
                value /= 1024.0
                unit++
            }
            return if (unit == 0) "$bytes B" else String.format(Locale.US, "%.1f %s", value, units[unit])
        }
    }
}
