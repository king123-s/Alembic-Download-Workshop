package com.example.downloadmanager.ui.common

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import com.example.downloadmanager.domain.model.ChunkStatus

/**
 * Chunk 渲染数据契约：必须传入真实字节区间，而非只有百分比。
 *
 * @param startByte         Chunk 左闭区间起点
 * @param endExclusive      Chunk 右开区间终点
 * @param downloadedBytes   该 Chunk 已落盘字节数（相对 Chunk 起点，不是绝对文件偏移）
 * @param status            当前状态
 * @param segmentIndex      所属 Segment，用于着色
 */
data class ChunkRenderState(
    val startByte: Long,
    val endExclusive: Long,
    val downloadedBytes: Long,
    val status: ChunkStatus,
    val segmentIndex: Int
)

/**
 * 分段覆盖进度条（IDM 风格）。
 *
 * 横向位置严格按 `startByte / totalBytes` 计算，已下载部分按 Chunk 自身覆盖长度绘制；
 * 不会把某个 Segment 左侧整段涂满。空洞真实保留。
 */
class SegmentedProgressView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E9E6ED")
        style = Paint.Style.FILL
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private var totalBytes = 0L
    private var chunks: List<ChunkRenderState> = emptyList()

    fun setChunks(totalBytes: Long, chunks: List<ChunkRenderState>) {
        this.totalBytes = totalBytes
        this.chunks = chunks
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val radius = h / 2f
        // 轨道背景
        canvas.drawRoundRect(0f, 0f, w, h, radius, radius, trackPaint)

        if (totalBytes <= 0L || chunks.isEmpty()) return

        for (chunk in chunks) {
            val left = (chunk.startByte.toDouble() / totalBytes * w).toFloat().coerceIn(0f, w)
            val right = (chunk.endExclusive.toDouble() / totalBytes * w).toFloat().coerceIn(0f, w)
            if (right <= left) continue

            val fillColor = when (chunk.status) {
                ChunkStatus.COMPLETED -> SEGMENT_PALETTE[chunk.segmentIndex % SEGMENT_PALETTE.size]
                ChunkStatus.RUNNING -> COLOR_RUNNING
                ChunkStatus.FAILED -> COLOR_FAILED
                ChunkStatus.PENDING -> continue // 待下载：仅保留轨道背景
            }

            val doneWidth = when (chunk.status) {
                ChunkStatus.PENDING -> 0f
                else -> {
                    val len = (chunk.endExclusive - chunk.startByte).coerceAtLeast(0L)
                    if (len <= 0L) 0f
                    else (chunk.downloadedBytes.toDouble() / len * (right - left)).toFloat()
                        .coerceIn(0f, right - left)
                }
            }
            if (doneWidth <= 0f) continue

            fillPaint.color = fillColor
            val fillRight = left + doneWidth
            canvas.drawRoundRect(left, 0f, fillRight, h, radius, radius, fillPaint)
        }
    }

    companion object {
        private val SEGMENT_PALETTE = intArrayOf(
            Color.parseColor("#16845B"),
            Color.parseColor("#8C68C6"),
            Color.parseColor("#168F91"),
            Color.parseColor("#C15D91"),
            Color.parseColor("#64748B"),
            Color.parseColor("#D08032"),
            Color.parseColor("#3978C6"),
            Color.parseColor("#B96A20")
        )
        private val COLOR_RUNNING = Color.parseColor("#3978C6")
        private val COLOR_FAILED = Color.parseColor("#B43F45")
    }
}
