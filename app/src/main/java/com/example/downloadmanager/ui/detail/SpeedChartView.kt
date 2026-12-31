package com.example.downloadmanager.ui.detail

import android.content.Context
import android.graphics.Canvas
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

    private var points: List<Float> = emptyList()
    private val path = Path()

    fun setData(values: List<Float>) {
        points = values
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (points.size < 2) return
        val max = points.maxOrNull() ?: return
        if (max <= 0f) return
        val w = width.toFloat()
        val h = height.toFloat()
        val stepX = w / (points.size - 1)

        path.reset()
        points.forEachIndexed { index, v ->
            val x = index * stepX
            val y = h - (v / max) * (h - 4f) - 2f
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
    }
}