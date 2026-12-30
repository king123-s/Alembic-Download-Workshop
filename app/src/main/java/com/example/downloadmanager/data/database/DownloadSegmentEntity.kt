package com.example.downloadmanager.data.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 文件的固定连续区域（Segment）。Segment 是稳定的字节范围，用于统计与 UI 展示；
 * 连接池会动态领取 Segment 内的 Chunk，一个连接不永久绑定某个 Segment。
 *
 * 所有区间统一使用左闭右开 `[startByte, endExclusive)`。
 */
@Entity(
    tableName = "download_segments",
    indices = [Index(value = ["taskId", "segmentIndex"])]
)
data class DownloadSegmentEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val taskId: Long,
    val segmentIndex: Int,
    val startByte: Long,
    val endExclusive: Long,
    /** 当前 Segment 累计有效落盘字节数（可由 Chunk 汇总得到，此处做冗余以加速 UI） */
    val downloadedBytes: Long = 0L,
    /** 已完成 Chunk 的字节数 */
    val completedBytes: Long = 0L
)
