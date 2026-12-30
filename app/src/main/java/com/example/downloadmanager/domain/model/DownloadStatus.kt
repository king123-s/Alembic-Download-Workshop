package com.example.downloadmanager.domain.model

/**
 * 下载任务的业务状态，持久化在 Room 中，是 UI 与调度逻辑的唯一状态来源。
 *
 * 注意：它与 WorkManager 的 WorkInfo.State 完全独立。
 * WorkInfo.State 只描述"某一次 WorkRequest 的执行情况"（ENQUEUED / RUNNING / SUCCEEDED / FAILED / CANCELLED），
 * 无法表达 排队 / 暂停 / 可续传 等业务语义，因此不能互相替代。
 */
enum class DownloadStatus {
    /** 任务刚创建，尚未进入调度队列（瞬时状态，正常情况下很快转为 QUEUED 或 DOWNLOADING） */
    PENDING,

    /** 已进入队列，等待空闲的并发槽位 */
    QUEUED,

    /** 已获得并发槽位，Worker 正在执行（或即将开始执行）下载 */
    DOWNLOADING,

    /** 用户暂停：已保留临时文件，可断点续传 */
    PAUSED,

    /** 下载完成：临时文件已重命名为最终文件 */
    COMPLETED,

    /** 下载失败：错误信息已保存，临时文件保留以便重试时续传 */
    FAILED,

    /** 用户取消：临时文件已清理 */
    CANCELLED
}
