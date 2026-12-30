package com.example.downloadmanager.domain.model

/**
 * 下载引擎模式。
 *
 * - [SINGLE]：现有单连接流式下载路径（Range 不支持、未知长度、资源无强验证器时使用）；
 * - [MULTI_RANGE]：多连接分段下载路径（Range 探测成功且文件满足分段门槛后使用）。
 */
enum class EngineMode {
    SINGLE,
    MULTI_RANGE
}

/**
 * 分段选择策略。第一版只实现 [HYBRID_SPEED] 与 [IN_ORDER]，
 * 其余策略保留接口位，未提前实现。
 */
enum class SchedulerMode {
    /** 启动铺开 + 按吞吐/剩余工作量调度 + Work Stealing（默认） */
    HYBRID_SPEED,

    /** 优先领取文件偏移较小的 Chunk */
    IN_ORDER
}

/**
 * Chunk（最小调度工作单元）的持久化状态。
 * 延迟重试通过 [DownloadChunkEntity.nextRetryAt] 表达，不引入独立状态。
 */
enum class ChunkStatus {
    PENDING,
    RUNNING,
    COMPLETED,
    FAILED
}
