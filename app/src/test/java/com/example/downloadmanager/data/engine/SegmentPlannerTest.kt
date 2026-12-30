package com.example.downloadmanager.data.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SegmentPlannerTest {

    @Test
    fun chunkSize_clampsToRange() {
        assertEquals(4L * 1024 * 1024, SegmentPlanner.calculateChunkSize(1L * 1024 * 1024, 8))
        assertEquals(32L * 1024 * 1024, SegmentPlanner.calculateChunkSize(8L * 1024 * 1024 * 1024, 8))
        assertTrue(SegmentPlanner.calculateChunkSize(100L * 1024 * 1024, 8) in
            4L * 1024 * 1024..32L * 1024 * 1024)
    }

    @Test
    fun segmentCount_respectsConnectionsAndMinSplit() {
        assertEquals(8, SegmentPlanner.segmentCount(1L * 1024 * 1024 * 1024, 8, 8L * 1024 * 1024))
        assertEquals(4, SegmentPlanner.segmentCount(32L * 1024 * 1024, 8, 8L * 1024 * 1024))
        // 文件太小：至少 1 段
        assertEquals(1, SegmentPlanner.segmentCount(1L * 1024 * 1024, 16, 8L * 1024 * 1024))
    }

    @Test
    fun plan_coversFullFileWithoutGapsOrOverlaps() {
        val sizes = listOf(10L * 1024 * 1024, 100L * 1024 * 1024, 1025L * 1024 * 1024)
        for (fileSize in sizes) {
            val plan = SegmentPlanner.plan(fileSize, 8, 8L * 1024 * 1024)
            val chunks = plan.chunks.sortedBy { it.chunkIndex }

            assertEquals(0L, chunks.first().startByte)
            assertEquals(fileSize, chunks.last().endExclusive)

            for (i in 1 until chunks.size) {
                assertEquals(
                    "相邻 Chunk 必须无空洞无重叠",
                    chunks[i - 1].endExclusive,
                    chunks[i].startByte
                )
            }

            // 每个 Chunk 都落在某个 Segment 范围内
            val segByIndex = plan.segments.associateBy { it.index }
            chunks.forEach { c ->
                val seg = segByIndex.getValue(c.segmentIndex)
                assertTrue(c.startByte >= seg.startByte && c.endExclusive <= seg.endExclusive)
            }
        }
    }

    @Test
    fun plan_segmentsPartitionFile() {
        val plan = SegmentPlanner.plan(1L * 1024 * 1024 * 1024, 8, 8L * 1024 * 1024)
        assertEquals(0L, plan.segments.first().startByte)
        assertEquals(1L * 1024 * 1024 * 1024, plan.segments.last().endExclusive)
        for (i in 1 until plan.segments.size) {
            assertEquals(plan.segments[i - 1].endExclusive, plan.segments[i].startByte)
        }
    }
}
