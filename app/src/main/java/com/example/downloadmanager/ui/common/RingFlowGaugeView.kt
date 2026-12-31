package com.example.downloadmanager.ui.common

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import androidx.core.graphics.ColorUtils
import kotlin.math.*

/** 环形液体测速表：单位 Mb/s，刻度分段不等距，低速段更敏感。 */
class RingFlowGaugeView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    View(context, attrs) {

    private val stops = floatArrayOf(0f, 10f, 50f, 100f, 250f, 500f, 1000f)
    private val green = Color.parseColor("#3FBF7F")
    private val blue = Color.parseColor("#3B8FE8")
    private val yellow = Color.parseColor("#F2C230")
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val outer = RectF()
    private val inner = RectF()

    private var target = 0f
    private var shown = 0f
    private var phase = 0f
    private var lastNanos = 0L
    private var flowAnimating = false

    fun setSpeed(mbps: Float) {
        target = mbps.coerceIn(0f, 1000f)
        if (!flowAnimating) shown = target
        contentDescription = "下载速度 ${target.roundToInt()} 兆比特每秒"
        invalidate()
    }

    fun setFlowAnimating(animating: Boolean) {
        flowAnimating = animating
        if (!animating) {
            shown = target
            lastNanos = 0L
        }
        invalidate()
    }

    private fun fraction(v: Float): Float {
        for (i in 1 until stops.size) if (v <= stops[i])
            return (i - 1 + (v - stops[i - 1]) / (stops[i] - stops[i - 1])) / (stops.size - 1)
        return 1f
    }

    private fun colorAt(f: Float) =
        if (f < .5f) ColorUtils.blendARGB(green, blue, f * 2)
        else ColorUtils.blendARGB(blue, yellow, (f - .5f) * 2)

    override fun onMeasure(w: Int, h: Int) {
        val preferred = (184 * d).toInt()
        val maxWidth = if (MeasureSpec.getMode(w) == MeasureSpec.UNSPECIFIED) preferred else MeasureSpec.getSize(w)
        val maxHeight = if (MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED) preferred else MeasureSpec.getSize(h)
        val size = min(maxWidth, maxHeight).coerceAtLeast((96 * d).toInt())
        setMeasuredDimension(size, size)
    }

    override fun onDraw(canvas: Canvas) {
        val now = System.nanoTime()
        val dt = if (lastNanos == 0L) 0f else min((now - lastNanos) / 1e9f, .05f)
        lastNanos = now
        shown += (target - shown) * min(1f, dt * 5f)
        val f = fraction(shown)
        if (flowAnimating) phase += dt * (1.5f + 10f * f)

        val cx = width / 2f
        val cy = height / 2f
        val band = 17 * d
        val r = min(cx, cy) - band / 2 - 7 * d
        val color = colorAt(f)

        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        outer.set(cx - r, cy - r, cx + r, cy + r)
        paint.strokeWidth = band + 8 * d
        paint.color = Color.parseColor("#B68B4C")
        canvas.drawArc(outer, START, SWEEP, false, paint)
        paint.strokeWidth = band + 2 * d
        paint.color = Color.parseColor("#120D0B")
        canvas.drawArc(outer, START, SWEEP, false, paint)

        val sweep = SWEEP * f
        if (sweep > .5f) {
            // 液体：外缘为圆弧，内缘为随流动相位起伏的波面
            val ro = r + band / 2 - 2 * d
            outer.set(cx - ro, cy - ro, cx + ro, cy + ro)
            path.reset()
            path.arcTo(outer, START, sweep, true)
            var a = sweep
            while (a >= 0f) {
                val ri = r - band / 2 + 4 * d + sin(a * .16f - phase) * 2.5f * d
                val rad = Math.toRadians((START + a).toDouble())
                path.lineTo(cx + ri * cos(rad).toFloat(), cy + ri * sin(rad).toFloat())
                a -= 3f
            }
            path.close()
            paint.style = Paint.Style.FILL
            paint.color = color
            canvas.drawPath(path, paint)

            // 气泡沿环从左向右漂移
            paint.color = Color.argb(150, 255, 255, 255)
            for (i in 0 until 12) {
                val pos = (i * 41f + phase * 12f) % SWEEP
                if (pos > sweep - 3f) continue
                val rad = Math.toRadians((START + pos).toDouble())
                val br = r + ((i % 3) - 1) * 4 * d
                canvas.drawCircle(cx + br * cos(rad).toFloat(), cy + br * sin(rad).toFloat(),
                    (1.2f + i % 3 * .7f) * d, paint)
            }
        }

        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        paint.color = Color.parseColor("#F5E9D3")
        paint.textSize = 31 * d
        canvas.drawText(if (shown < 100) "%.1f".format(shown) else "%.0f".format(shown), cx, cy + 8 * d, paint)
        paint.textSize = 11 * d
        paint.color = color
        canvas.drawText("Mb/s", cx, cy + 32 * d, paint)
        paint.textSize = 8.5f * d
        paint.color = Color.parseColor("#CDB898")
        for (i in stops.indices) {
            val rad = Math.toRadians((START + SWEEP * i / (stops.size - 1)).toDouble())
            val tr = r - band / 2 - 11 * d
            canvas.drawText(stops[i].toInt().toString(),
                cx + tr * cos(rad).toFloat(), cy + tr * sin(rad).toFloat() + 3 * d, paint)
        }

        // 静止且读数为零时停止重绘
        if (isShown && flowAnimating) postInvalidateOnAnimation() else lastNanos = 0L
    }

    private companion object {
        const val START = 135f
        const val SWEEP = 270f
    }
}
