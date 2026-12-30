package com.example.downloadmanager.data.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class Sha256Test {

    @Test
    fun `computeHex 计算已知内容 SHA256`() {
        val tmp = File.createTempFile("sha", ".bin")
        try {
            tmp.writeBytes("abc".toByteArray())
            // NIST 标准测试向量 SHA-256("abc")
            assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                Sha256.computeHex(tmp)
            )
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `parseSha256Hex 解析十六进制摘要`() {
        val hex = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        assertEquals(hex, Sha256.parseSha256Hex(hex))
        assertEquals(hex, Sha256.parseSha256Hex(null, "sha-256=$hex"))
        assertEquals(hex, Sha256.parseSha256Hex(hex.uppercase()))
    }

    @Test
    fun `parseSha256Hex 不识别 base64 形式与空输入`() {
        assertNull(Sha256.parseSha256Hex("sha-256=:b64content:", null))
        assertNull(Sha256.parseSha256Hex(null, ""))
    }

    @Test
    fun `不同内容产生不同摘要`() {
        val a = File.createTempFile("sha-a", ".bin")
        val b = File.createTempFile("sha-b", ".bin")
        try {
            a.writeBytes("abc".toByteArray())
            b.writeBytes("abd".toByteArray())
            // 内容不同（损坏）→ 摘要不同，下载完成比对据此拒绝将损坏文件标记为完成
            assertNotEquals(Sha256.computeHex(a), Sha256.computeHex(b))
        } finally {
            a.delete()
            b.delete()
        }
    }
}
