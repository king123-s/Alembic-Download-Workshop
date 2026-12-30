package com.example.downloadmanager.data.engine

import java.io.File
import java.security.MessageDigest

/**
 * SHA-256 文件校验工具。
 *
 * - 流式计算，不把整个文件读入内存（固定 64 KiB 缓冲区）；
 * - 支持从 `X-Checksum-Sha256` / `Digest: sha-256=<hex>` 解析十六进制摘要；
 * - 本地计算成功仅表示文件自身的摘要，不能证明与服务器原始文件一致（除非与服务器摘要比对）。
 */
object Sha256 {

    private const val BUFFER_SIZE = 64 * 1024
    private val HEX64 = Regex("[0-9a-fA-F]{64}")
    private val DIGEST_SHA256_HEX = Regex("sha-256=([0-9a-fA-F]{64})", RegexOption.IGNORE_CASE)

    /** 流式计算文件 SHA-256，返回小写十六进制串；失败返回 null */
    fun computeHex(file: File): String? = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(BUFFER_SIZE)
            while (true) {
                val n = input.read(buf)
                if (n == -1) break
                md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }.getOrNull()

    /**
     * 从若干响应头中解析十六进制 SHA-256 摘要。
     * 支持：`X-Checksum-Sha256: <hex>`、`Digest: sha-256=<hex>`（仅 hex 形式，base64 形式暂不支持）。
     */
    fun parseSha256Hex(vararg headers: String?): String? {
        for (header in headers) {
            val value = header?.trim()?.takeIf { it.isNotBlank() } ?: continue
            if (value.matches(HEX64)) return value.lowercase()
            val m = DIGEST_SHA256_HEX.find(value) ?: continue
            val hex = m.groupValues.getOrNull(1)?.trim()
            if (hex != null && hex.matches(HEX64)) return hex.lowercase()
        }
        return null
    }
}
