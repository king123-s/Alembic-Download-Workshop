package com.example.downloadmanager.data.engine

import com.example.downloadmanager.domain.model.EngineMode

/**
 * 多连接下载的准入 / 续传纯决策逻辑（无 IO、无副作用），便于单元测试覆盖边界情况。
 */
internal object ResumeDecision {

    /** 探测失败且任务已有分段进度时，不能当作"不支持 Range"，必须失败重试，避免误删进度 */
    fun shouldFailProbe(probeFailed: Boolean, wasMulti: Boolean): Boolean =
        probeFailed && wasMulti

    /**
     * 服务器版本一致性判定。
     * - 有强 ETag 时：ETag 与 Last-Modified 必须同时一致；
     * - 无强 ETag 时：仅当服务器也未返回 ETag 且 Last-Modified 存在并一致才认为同版本（可靠性低于强 ETag）。
     */
    fun sameVersion(
        taskStrongEtag: String?,
        infoStrongEtag: String?,
        taskLastModified: String?,
        infoLastModified: String?
    ): Boolean = if (taskStrongEtag != null) {
        taskStrongEtag == infoStrongEtag && taskLastModified == infoLastModified
    } else {
        infoStrongEtag == null &&
            taskLastModified != null && taskLastModified == infoLastModified
    }

    /**
     * 是否可续传：多连接模式、存在分段、临时文件完整且长度与服务器一致、版本一致、总长度已知且一致。
     */
    fun canResume(
        engineMode: EngineMode,
        hasChunks: Boolean,
        tempFileExists: Boolean,
        tempFileLength: Long,
        infoTotalBytes: Long,
        taskTotalBytes: Long,
        sameVersion: Boolean
    ): Boolean = engineMode == EngineMode.MULTI_RANGE &&
        hasChunks &&
        tempFileExists &&
        tempFileLength == infoTotalBytes &&
        sameVersion &&
        taskTotalBytes > 0L &&
        taskTotalBytes == infoTotalBytes
}
