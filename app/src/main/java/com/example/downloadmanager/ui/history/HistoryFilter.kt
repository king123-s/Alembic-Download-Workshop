package com.example.downloadmanager.ui.history

import android.content.Intent
import com.example.downloadmanager.domain.model.DownloadStatus

/** 历史档案状态筛选 */
enum class HistoryStatus(val statuses: List<DownloadStatus>?) {
    ALL(null),
    COMPLETED(listOf(DownloadStatus.COMPLETED)),
    FAILED(listOf(DownloadStatus.FAILED)),
    CANCELLED(listOf(DownloadStatus.CANCELLED)),
    /** 成功率依据：成功 + 失败 */
    COMPLETED_AND_FAILED(listOf(DownloadStatus.COMPLETED, DownloadStatus.FAILED))
}

/** 时间范围筛选；[days] 为 null 表示全部历史（数据库中仍保留的记录） */
enum class HistoryRange(val days: Int?) {
    DAYS_7(7), DAYS_30(30), DAYS_90(90), ALL(null)
}

/**
 * 历史档案筛选条件（统计页 → 档案室的统一传参契约）。
 * [startMs] / [endMs] 为显式时间窗（如「今天」「某一天」），优先于 [range]。
 * 注意：时间范围只影响查询，不会删除任何数据库记录。
 */
data class HistoryFilter(
    val status: HistoryStatus = HistoryStatus.ALL,
    /** 文件类型键（VIDEO/AUDIO/IMAGE/ARCHIVE/DOCUMENT/GENERIC），null 表示不限 */
    val fileType: String? = null,
    val range: HistoryRange = HistoryRange.ALL,
    val startMs: Long? = null,
    val endMs: Long? = null
) {
    val isDefault: Boolean get() =
        status == HistoryStatus.ALL && fileType == null && range == HistoryRange.ALL &&
            startMs == null && endMs == null

    fun toIntentExtras(intent: Intent): Intent = intent.apply {
        putExtra(EXTRA_STATUS, status.name)
        fileType?.let { putExtra(EXTRA_FILE_TYPE, it) }
        putExtra(EXTRA_RANGE, range.name)
        startMs?.let { putExtra(EXTRA_START_MS, it) }
        endMs?.let { putExtra(EXTRA_END_MS, it) }
    }

    companion object {
        private const val EXTRA_STATUS = "history_status"
        private const val EXTRA_FILE_TYPE = "history_file_type"
        private const val EXTRA_RANGE = "history_range"
        private const val EXTRA_START_MS = "history_start_ms"
        private const val EXTRA_END_MS = "history_end_ms"

        fun fromIntent(intent: Intent): HistoryFilter {
            val status = intent.getStringExtra(EXTRA_STATUS)
                ?.let { runCatching { HistoryStatus.valueOf(it) }.getOrNull() }
                ?: HistoryStatus.ALL
            val range = intent.getStringExtra(EXTRA_RANGE)
                ?.let { runCatching { HistoryRange.valueOf(it) }.getOrNull() }
                ?: HistoryRange.ALL
            return HistoryFilter(
                status = status,
                fileType = intent.getStringExtra(EXTRA_FILE_TYPE),
                range = range,
                startMs = if (intent.hasExtra(EXTRA_START_MS)) intent.getLongExtra(EXTRA_START_MS, 0L) else null,
                endMs = if (intent.hasExtra(EXTRA_END_MS)) intent.getLongExtra(EXTRA_END_MS, 0L) else null
            )
        }
    }
}
