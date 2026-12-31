package com.example.downloadmanager.ui.detail

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.example.downloadmanager.R

/**
 * 极简网络速度曲线（真实采样数据，无第三方图表库）。
 */
class SpeedChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.status_downloading_bright)
        strokeWidth = 4f
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.status_downloading_bright)
        alpha = 40
        style = Paint.Style.FILL
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(42, 182, 139, 76)
        strokeWidth = resources.displayMetrics.density
    }
    private val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.status_downloading_bright)
        style = Paint.Style.FILL
    }
    private val pointRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.status_downloading_bright)
        alpha = 70
        style = Paint.Style.FILL
    }

    private var points: List<Float> = emptyList()
    private val path = Path()
    private var historyStyle = false

    /** Draw the brass grid and luminous sample points used on the history chart. */
    fun setHistoryStyle(darkSurface: Boolean) {
        historyStyle = true
        val lineColor = ContextCompat.getColor(
            context,
            if (darkSurface) R.color.status_downloading_bright else R.color.status_downloading
        )
        linePaint.color = lineColor
        fillPaint.color = lineColor
        fillPaint.alpha = if (darkSurface) 36 else 24
        pointPaint.color = lineColor
        pointRingPaint.color = lineColor
        invalidate()
    }

    fun setData(values: List<Float>) {
        points = values
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (historyStyle) {
            for (row in 0..3) {
                val y = h * row / 3f
                canvas.drawLine(0f, y, w, y, gridPaint)
            }
            for (column in 0..5) {
                val x = w * column / 5f
                canvas.drawLine(x, 0f, x, h, gridPaint)
            }
        }
        if (points.size < 2) return
        val max = points.maxOrNull() ?: return
        if (max <= 0f) return
        val density = resources.displayMetrics.density
        val inset = if (historyStyle) 2f * density else 0f
        val chartWidth = (w - inset * 2).coerceAtLeast(0f)
        val stepX = chartWidth / (points.size - 1)
        val min = points.minOrNull() ?: return
        val spread = max - min
        val top = 12f * density
        val bottom = h - 8f * density

        fun yFor(value: Float): Float {
            if (!historyStyle) return h - (value / max) * (h - 8f * density) - 4f * density
            val normalized = if (spread > 0f) (value - min) / spread else 0.5f
            return bottom - normalized * (bottom - top)
        }

        path.reset()
        points.forEachIndexed { index, v ->
            val x = inset + index * stepX
            val y = yFor(v)
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        // 填充
        canvas.save()
        val fill = Path(path)
        fill.lineTo(w, h)
        fill.lineTo(0f, h)
        fill.close()
        canvas.drawPath(fill, fillPaint)
        canvas.restore()
        canvas.drawPath(path, linePaint)
        if (historyStyle) {
            points.forEachIndexed { index, value ->
                val x = inset + index * stepX
                val y = yFor(value)
                canvas.drawCircle(x, y, 5f * density, pointRingPaint)
                canvas.drawCircle(x, y, 2.7f * density, pointPaint)
            }
        }
    }
}
