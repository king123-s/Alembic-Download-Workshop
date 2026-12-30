package com.example.downloadmanager.data.engine

/**
 * Segment / Chunk 切分规划器（纯函数，可单测）。
 *
 * 三层概念：
 * - Task：一个文件下载任务；
 * - Segment：文件中的固定连续区域（UI 与统计单位）；
 * - Chunk：真正被连接领取的最小调度单元，属于某个 Segment。
 *
 * 所有区间统一左闭右开 `[startByte, endExclusive)`，保证完整覆盖、无重叠、无空洞。
 */
object SegmentPlanner {

    data class SegmentSpec(
        val index: Int,
        val startByte: Long,
        val endExclusive: Long
    ) {
        val length: Long get() = endExclusive - startByte
    }

    data class ChunkSpec(
        val segmentIndex: Int,
        val chunkIndex: Int,
        val startByte: Long,
        val endExclusive: Long
    ) {
        val length: Long get() = endExclusive - startByte
    }

    data class SegmentPlan(
        val segments: List<SegmentSpec>,
        val chunks: List<ChunkSpec>
    )

    /**
     * 动态 Chunk 大小：目标是让每个活动连接平均有约 8 个 Chunk 可领取，
     * 同时限制在 [4 MiB, 32 MiB] 之间。
     */
    fun calculateChunkSize(
        fileSize: Long,
        targetConnections: Int
    ): Long {
        val desiredChunkCount = maxOf(1, targetConnections * DownloadEngineSettings.CHUNKS_PER_CONNECTION)
        val raw = fileSize / desiredChunkCount
        return raw.coerceIn(
            DownloadEngineSettings.MIN_CHUNK_SIZE,
            DownloadEngineSettings.MAX_CHUNK_SIZE
        )
    }

    /** Segment 数量：不超过连接数上限，也不超过 `fileSize / minSplitSize`。 */
    fun segmentCount(
        fileSize: Long,
        maxConnections: Int,
        minSplitSizeBytes: Long
    ): Int {
        val bySize = if (minSplitSizeBytes > 0L) {
            (fileSize / minSplitSizeBytes).toInt()
        } else {
            Int.MAX_VALUE
        }
        return minOf(maxConnections, maxOf(1, bySize)).coerceAtLeast(1)
    }

    /**
     * 将 `[0, fileSize)` 划分为 Segment，再按动态 Chunk 大小切分每个 Segment。
     */
    fun plan(
        fileSize: Long,
        maxConnections: Int,
        minSplitSizeBytes: Long
    ): SegmentPlan {
        require(fileSize > 0L) { "fileSize 必须大于 0" }
        val count = segmentCount(fileSize, maxConnections, minSplitSizeBytes)
        val chunkSize = calculateChunkSize(fileSize, maxConnections)

        val segments = divideRange(0L, fileSize, count).mapIndexed { i, (start, end) ->
            SegmentSpec(i, start, end)
        }

        val chunks = ArrayList<ChunkSpec>()
        segments.forEach { seg ->
            var cursor = seg.startByte
            var local = 0
            while (cursor < seg.endExclusive) {
                val end = minOf(cursor + chunkSize, seg.endExclusive)
                chunks.add(ChunkSpec(seg.index, chunks.size, cursor, end))
                cursor = end
                local++
            }
        }
        return SegmentPlan(segments, chunks)
    }

    /** 把 `[start, endExclusive)` 均分为 n 段，余数摊到前几段，保证无重叠无空洞。 */
    fun divideRange(start: Long, endExclusive: Long, n: Int): List<Pair<Long, Long>> {
        require(n >= 1)
        val total = endExclusive - start
        val base = total / n
        val remainder = (total % n).toInt()
        val result = ArrayList<Pair<Long, Long>>(n)
        var cursor = start
        for (i in 0 until n) {
            val len = base + if (i < remainder) 1L else 0L
            val end = cursor + len
            result.add(cursor to end)
            cursor = end
        }
        return result
    }
}
