package com.example.downloadmanager.data.engine

import com.example.downloadmanager.data.disk.DiskSpaceChecker
import com.example.downloadmanager.data.disk.DiskSpaceException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption

/**
 * 文件写入器：所有写入都是指定绝对文件偏移的 positional write（`FileChannel.write(buffer, position)`）。
 *
 * - 一个文件下载任务共享同一个 FileChannel（FileChannel 对多线程并发安全）；
 * - 不使用共享 `FileOutputStream` 指针并发 seek/write；
 * - 处理部分写入：Buffer 未写完时按新偏移继续写；
 * - 持续零进展（write 反复返回 0）会被安全抛出 IOException，避免死循环；
 * - 磁盘已满类错误会被识别并转为 [DiskSpaceException]；
 * - 每个连接只写自己 Chunk 的合法范围，越界由调用方在写入前校验。
 */
class FileChannelWriter(private val file: File) : AutoCloseable {

    private val channel: FileChannel = FileChannel.open(
        file.toPath(),
        StandardOpenOption.CREATE,
        StandardOpenOption.WRITE
    )

    /**
     * 设置文件逻辑长度：支持扩展与收缩。
     * 注意：逻辑扩展不等于物理磁盘已预留（可能是稀疏文件），不能用文件长度判断实际下载进度。
     * 失败不吞错误；磁盘已满会转为 [DiskSpaceException]。
     */
    fun setLength(size: Long) {
        guarded {
            val current = channel.size()
            when {
                size < current -> channel.truncate(size)
                size > current -> {
                    // FileChannel.truncate 只能收缩；扩展通过末尾写 1 字节实现逻辑长度
                    val one = ByteBuffer.wrap(byteArrayOf(0))
                    channel.position(size - 1)
                    channel.write(one)
                }
                else -> Unit
            }
        }
    }

    /**
     * 把 [buffer] 中的剩余字节从 [offset] 开始完整写入，返回**实际成功写入**的字节数。
     * 未写完整会继续循环写；持续零进展会抛 [IOException]；磁盘已满会抛 [DiskSpaceException]。
     *
     * @param onWrite 每次 `FileChannel.write` 成功写入 `n > 0` 字节后立即回调（在 IO 线程同步触发），
     *                用于异常路径也能获知已落盘的字节数，避免部分写入结果丢失。
     */
    suspend fun writeRange(
        offset: Long,
        buffer: ByteBuffer,
        onWrite: (Int) -> Unit = {}
    ): Int = withContext(Dispatchers.IO) {
        guarded {
            writeFully(buffer, offset, onWrite) { b, p -> channel.write(b, p) }
        }
    }

    /** 强制落盘（metaData 通常只需对完成/暂停检查点调用） */
    fun force(metaData: Boolean) {
        channel.force(metaData)
    }

    fun size(): Long = channel.size()

    override fun close() {
        runCatching { channel.close() }
    }

    /** 把磁盘已满类 IOException 统一转为 [DiskSpaceException]，其余原样抛出 */
    private inline fun <T> guarded(block: () -> T): T {
        try {
            return block()
        } catch (e: IOException) {
            if (DiskSpaceChecker.isDiskFull(e)) {
                throw DiskSpaceException(availableBytes = runCatching { file.usableSpace }.getOrDefault(0L))
            }
            throw e
        }
    }

    companion object {
        /** 连续零进展写次数超过该值视为 I/O 异常，避免无限循环 */
        internal const val MAX_ZERO_PROGRESS = 16
    }
}

/**
 * 把 [buffer] 剩余字节从 [startOffset] 开始完整写入，返回实际写入字节数。
 *
 * [write] 负责把字节写入指定位置并推进 `buffer.position()`（与 `FileChannel.write(ByteBuffer, Long)` 语义一致）。
 * [onWrite] 在每次 `write` 成功返回 `n > 0` 后立即回调该 `n`，用于在异常中断时保留已成功写入的字节数。
 * 该函数从 [FileChannelWriter] 中抽离出来，仅用于消除对 `FileChannel` 的依赖以便单元测试零进展/部分写入场景。
 *
 * @throws IOException 写入返回负数、或连续 [FileChannelWriter.MAX_ZERO_PROGRESS] 次零进展时抛出。
 */
internal fun writeFully(
    buffer: ByteBuffer,
    startOffset: Long,
    onWrite: (Int) -> Unit = {},
    write: (ByteBuffer, Long) -> Int
): Int {
    var position = startOffset
    var written = 0
    var zeroStreak = 0
    while (buffer.hasRemaining()) {
        val n = write(buffer, position)
        when {
            n < 0 -> throw IOException("写入失败（offset=$position）")
            n == 0 -> {
                zeroStreak++
                if (zeroStreak >= FileChannelWriter.MAX_ZERO_PROGRESS) {
                    throw IOException("写入零进展（offset=$position, written=$written, remaining=${buffer.remaining()}）")
                }
                Thread.yield()
            }
            else -> {
                zeroStreak = 0
                position += n
                written += n
                onWrite(n)
            }
        }
    }
    return written
}
