package com.example.downloadmanager.data.engine

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer

class FileChannelWriterTest {

    // ---------------------------------------------------------------------------------------------
    // writeFully：纯逻辑（不依赖 FileChannel / 协程）
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `writeFully 一次写完整 buffer`() {
        val data = byteArrayOf(1, 2, 3, 4, 5)
        val buffer = ByteBuffer.wrap(data)
        var seenOffset = -1L

        val written = writeFully(buffer, 10L) { b, pos ->
            seenOffset = pos
            val n = b.remaining()
            b.position(b.position() + n)
            n
        }

        assertEquals(5, written)
        assertEquals(10L, seenOffset)
        assertEquals(0, buffer.remaining())
    }

    @Test
    fun `writeFully 部分写入时循环补全且偏移正确`() {
        val buffer = ByteBuffer.wrap(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10))
        val positions = mutableListOf<Long>()
        val maxPerCall = 3

        val written = writeFully(buffer, 100L) { b, pos ->
            positions.add(pos)
            val n = minOf(b.remaining(), maxPerCall)
            b.position(b.position() + n)
            n
        }

        assertEquals(10, written)
        assertEquals(listOf(100L, 103L, 106L, 109L), positions)
        assertEquals(0, buffer.remaining())
    }

    @Test
    fun `writeFully 持续零进展时抛 IOException 而非死循环`() {
        val buffer = ByteBuffer.wrap(byteArrayOf(1, 2, 3))
        assertThrows(IOException::class.java) {
            writeFully(buffer, 0L) { _, _ -> 0 }
        }
    }

    @Test
    fun `writeFully 返回负数时抛 IOException`() {
        val buffer = ByteBuffer.wrap(byteArrayOf(1, 2, 3))
        assertThrows(IOException::class.java) {
            writeFully(buffer, 0L) { _, _ -> -1 }
        }
    }

    @Test
    fun `writeFully 空 buffer 返回 0 且不调用 write`() {
        val written = writeFully(ByteBuffer.allocate(0), 0L) { _, _ ->
            throw AssertionError("空 buffer 不应触发写入")
        }
        assertEquals(0, written)
    }

    @Test
    fun `onWrite 逐次回调累计量等于总写入量`() {
        val buffer = ByteBuffer.wrap(ByteArray(10))
        var acc = 0L
        var calls = 0
        val maxPerCall = 3

        val written = writeFully(buffer, 0L, onWrite = { acc += it; calls++ }) { b, _ ->
            val n = minOf(b.remaining(), maxPerCall)
            b.position(b.position() + n)
            n
        }

        assertEquals(10, written)
        assertEquals(10L, acc)
        assertEquals(4, calls) // 3 + 3 + 3 + 1
    }

    @Test
    fun `部分写入后连续零进展抛异常且可获取已写入量`() {
        val buffer = ByteBuffer.wrap(ByteArray(100))
        var writtenAcc = 0L

        assertThrows(IOException::class.java) {
            writeFully(buffer, 0L, onWrite = { writtenAcc += it }, write = partialThenStall(40))
        }
        assertEquals(40L, writtenAcc)
    }

    @Test
    fun `部分写入后异常恢复位置等于实际写入位置`() {
        var writtenAcc = 0L

        assertThrows(IOException::class.java) {
            writeFully(ByteBuffer.wrap(ByteArray(100)), 0L, onWrite = { writtenAcc += it }, write = partialThenStall(60))
        }
        // 异常后可靠恢复偏移 = 已成功写入字节数
        assertEquals(60L, writtenAcc)
    }

    @Test
    fun `异常后从已写位置重试不重复累计`() {
        val total = 100
        var accumulated = 0L

        // 第一次：写 40 字节后连续零进展失败
        assertThrows(IOException::class.java) {
            writeFully(ByteBuffer.wrap(ByteArray(total)), 0L, onWrite = { accumulated += it }, write = partialThenStall(40))
        }
        assertEquals(40L, accumulated)

        // 重试：从可靠偏移 40 继续写剩余 60 字节
        val remain = ByteBuffer.wrap(ByteArray(total - 40))
        val written = writeFully(remain, 40L, onWrite = { accumulated += it }) { b, _ ->
            val n = b.remaining()
            b.position(b.position() + n)
            n
        }

        assertEquals(60, written)
        assertEquals(100L, accumulated) // 不重复累计已写字节
    }

    // 模拟「先成功写入 writeOk 字节，随后持续零进展」的底层 write 行为
    private fun partialThenStall(writeOk: Int): (ByteBuffer, Long) -> Int {
        var remainingOk = writeOk
        return { b, _ ->
            if (remainingOk > 0) {
                val n = minOf(b.remaining(), remainingOk)
                b.position(b.position() + n)
                remainingOk -= n
                n
            } else {
                0
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // FileChannelWriter.writeRange：真实文件定位写入
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `writeRange 在指定偏移写入且返回实际字节数`() = runBlocking {
        val tmp = File.createTempFile("fwtest", ".bin")
        try {
            val writer = FileChannelWriter(tmp)
            writer.setLength(1024L)

            val data = ByteArray(10) { it.toByte() }
            val written = writer.writeRange(50L, ByteBuffer.wrap(data))

            assertEquals(10, written)
            writer.force(false)
            writer.close()

            RandomAccessFile(tmp, "r").use { raf ->
                raf.seek(50L)
                val read = ByteArray(10)
                raf.readFully(read)
                assertArrayEquals(data, read)
            }
            // setLength 现在会真正扩展文件逻辑长度到 1024
            assertEquals(1024L, tmp.length())
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `writeRange 部分写入后最终文件内容完整`() = runBlocking {
        val tmp = File.createTempFile("fwtest", ".bin")
        try {
            val writer = FileChannelWriter(tmp)
            val data = byteArrayOf(9, 8, 7, 6, 5, 4, 3, 2, 1, 0)
            val written = writer.writeRange(0L, ByteBuffer.wrap(data))

            assertEquals(10, written)
            writer.force(false)
            writer.close()

            RandomAccessFile(tmp, "r").use { raf ->
                val read = ByteArray(10)
                raf.readFully(read)
                assertArrayEquals(data, read)
            }
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `setLength 扩展文件逻辑长度`() {
        val tmp = File.createTempFile("fwlen", ".bin")
        try {
            val writer = FileChannelWriter(tmp)
            writer.setLength(1024L)
            assertEquals(1024L, writer.size())
            writer.close()
            assertEquals(1024L, tmp.length())
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `setLength 缩短文件`() {
        val tmp = File.createTempFile("fwlen", ".bin")
        try {
            val writer = FileChannelWriter(tmp)
            writer.setLength(1024L)
            writer.setLength(100L)
            assertEquals(100L, writer.size())
            writer.close()
            assertEquals(100L, tmp.length())
        } finally {
            tmp.delete()
        }
    }
}
