package com.example.downloadmanager.data.engine

import com.example.downloadmanager.domain.model.EngineMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 多连接下载的准入 / 续传决策单元测试，覆盖修复 1、2 引入的边界情况。
 */
class ResumeDecisionTest {

    // ---------------------------------------------------------------------------------------------
    // 修复 1：探测失败且已有分段进度时，不能当作"不支持 Range"
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `多连接且探测失败时要求失败重试`() {
        assertTrue(ResumeDecision.shouldFailProbe(probeFailed = true, wasMulti = true))
    }

    @Test
    fun `单连接探测失败不触发保护`() {
        assertFalse(ResumeDecision.shouldFailProbe(probeFailed = true, wasMulti = false))
    }

    @Test
    fun `探测成功不触发保护`() {
        assertFalse(ResumeDecision.shouldFailProbe(probeFailed = false, wasMulti = true))
    }

    // ---------------------------------------------------------------------------------------------
    // 修复 2：.part 缺失 / 长度不符 / 版本一致性
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `part 文件缺失不可续传`() {
        assertFalse(
            ResumeDecision.canResume(
                engineMode = EngineMode.MULTI_RANGE,
                hasChunks = true,
                tempFileExists = false,
                tempFileLength = 0L,
                infoTotalBytes = 100L,
                taskTotalBytes = 100L,
                sameVersion = true
            )
        )
    }

    @Test
    fun `part 长度与服务器不符不可续传`() {
        assertFalse(
            ResumeDecision.canResume(
                engineMode = EngineMode.MULTI_RANGE,
                hasChunks = true,
                tempFileExists = true,
                tempFileLength = 50L,
                infoTotalBytes = 100L,
                taskTotalBytes = 100L,
                sameVersion = true
            )
        )
    }

    @Test
    fun `多连接且 part 完整且版本一致可续传`() {
        assertTrue(
            ResumeDecision.canResume(
                engineMode = EngineMode.MULTI_RANGE,
                hasChunks = true,
                tempFileExists = true,
                tempFileLength = 100L,
                infoTotalBytes = 100L,
                taskTotalBytes = 100L,
                sameVersion = true
            )
        )
    }

    @Test
    fun `强 ETag 不一致不可续传`() {
        val same = ResumeDecision.sameVersion(
            taskStrongEtag = "\"v1\"",
            infoStrongEtag = "\"v2\"",
            taskLastModified = "t",
            infoLastModified = "t"
        )
        assertFalse(same)
    }

    @Test
    fun `仅 Last-Modified 且一致可续传`() {
        assertTrue(
            ResumeDecision.sameVersion(null, null, "Mon, 30 Dec 2026 10:00:00 GMT", "Mon, 30 Dec 2026 10:00:00 GMT")
        )
    }

    @Test
    fun `仅 Last-Modified 且源文件改变不可续传`() {
        assertFalse(
            ResumeDecision.sameVersion(null, null, "Mon, 30 Dec 2026 10:00:00 GMT", "Tue, 31 Dec 2026 10:00:00 GMT")
        )
    }

    @Test
    fun `缺少 Last-Modified 不可仅凭其续传`() {
        assertFalse(ResumeDecision.sameVersion(null, null, null, null))
    }

    @Test
    fun `任务无 ETag 但服务器出现 ETag 视为版本变化`() {
        assertFalse(ResumeDecision.sameVersion(null, "\"new\"", "t", "t"))
    }
}
