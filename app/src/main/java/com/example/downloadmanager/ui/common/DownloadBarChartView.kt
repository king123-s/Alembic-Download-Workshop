package com.example.downloadmanager.ui.common

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.format.Formatter
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/**
 * 下载趋势柱状图（炼金仪表盘组件）。
 *
 * 细线柱体 + 少量装饰，支持点击柱体高亮并回调选中项。
 */
class DownloadBarChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    data class BarEntry(val label: String, val value: Long)

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val selectedBarPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B9A58B")
        textSize = 10f * resources.displayMetrics.density
        textAlign = Paint.Align.CENTER
    }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#668A6938")
        strokeWidth = 1f * resources.displayMetrics.density
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2BB68B4C")
        strokeWidth = 1f * resources.displayMetrics.density
    }

    private var entries: List<BarEntry> = emptyList()
    private var selectedIndex = -1
    var onBarSelected: ((Int) -> Unit)? = null

    private val density: Float get() = resources.displayMetrics.density

    init {
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun setData(entries: List<BarEntry>) {
        this.entries = entries
        this.selectedIndex = -1
        updateContentDescription()
        invalidate()
    }

    fun setSelectedIndex(index: Int) {
        if (index != selectedIndex) {
            selectedIndex = index.coerceIn(-1, entries.size - 1)
            updateContentDescription()
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f || entries.isEmpty()) return

        val labelBand = 16f * density
        val chartH = h - labelBand
        val maxValue = entries.maxOfOrNull { it.value }?.coerceAtLeast(1L) ?: 1L
        val slot = w / entries.size
        val barW = (slot * 0.42f).coerceAtMost(22f * density)

        barPaint.color = Color.parseColor("#A77A3F")
        selectedBarPaint.color = Color.parseColor("#E4C27D")

        // Soft brass guide lines and the ruled baseline make the chart easier to scan.
        canvas.drawLine(0f, chartH * 0.33f, w, chartH * 0.33f, gridPaint)
        canvas.drawLine(0f, chartH * 0.66f, w, chartH * 0.66f, gridPaint)
        canvas.drawLine(0f, chartH, w, chartH, axisPaint)

        entries.forEachIndexed { i, entry ->
            val cx = slot * i + slot / 2f
            val barH = if (entry.value <= 0L) 2f * density
                else ((entry.value.toDouble() / maxValue.toDouble()).toFloat() * (chartH - 8f * density)).coerceAtLeast(2f * density)
            val top = chartH - barH
            val paint = if (i == selectedIndex) selectedBarPaint else barPaint
            canvas.drawRoundRect(cx - barW / 2f, top, cx + barW / 2f, chartH, 3f * density, 3f * density, paint)
            val labelStep = if (entries.size > 20) 7 else 1
            if (i % labelStep == 0) {
                canvas.drawText(entry.label, cx, h - 5f * density, labelPaint)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> return entries.isNotEmpty()
            MotionEvent.ACTION_UP -> {
                if (entries.isEmpty()) return false
                val slot = width.toFloat() / entries.size
                val index = (event.x / slot).toInt().coerceIn(0, entries.size - 1)
                setSelectedIndex(index)
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> return true
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        if (selectedIndex in entries.indices) onBarSelected?.invoke(selectedIndex)
        return true
    }

    private fun updateContentDescription() {
        val selected = entries.getOrNull(selectedIndex)
        contentDescription = if (selected == null) {
            "下载趋势图"
        } else {
            "下载趋势图，${selected.label}，${Formatter.formatFileSize(context, selected.value)}"
        }
    }
}
