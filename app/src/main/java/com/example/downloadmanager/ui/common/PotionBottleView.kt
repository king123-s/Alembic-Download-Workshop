package com.example.downloadmanager.ui.common

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 状态驱动的玻璃药剂瓶。
 *
 * 液面与液色分别绑定真实进度和既定文件类型色；玻璃瓶体、瓶颈、软木塞、
 * 黄铜箍、液面反光与折射高光均由 Canvas 绘制。仅下载中运行低频液面动效。
 */
class PotionBottleView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val bodyPath = Path()
    private val liquidPath = Path()
    private val rect = RectF()

    private var progress = 0f
    private var liquidColor = Color.parseColor("#2EC4B6")
    private var active = false
    private var completed = false
    private var phase = 0f
    private var waveAnimator: ValueAnimator? = null

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun setLiquidColor(color: Int) {
        if (liquidColor == color) return
        liquidColor = color
        invalidate()
    }

    fun setProgress(percent: Int) {
        val value = percent.coerceIn(0, 100) / 100f
        if (progress == value) return
        progress = value
        invalidate()
    }

    fun setActive(value: Boolean) {
        if (active == value) return
        active = value
        if (value && isAttachedToWindow && visibility == VISIBLE) startWave() else stopWave()
        invalidate()
    }

    fun setCompleted(value: Boolean) {
        if (completed == value) return
        completed = value
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        val scale = min(width / 100f, height / 122f)
        canvas.save()
        canvas.translate((width - 100f * scale) / 2f, (height - 122f * scale) / 2f)
        drawBottle(canvas, scale)
        canvas.restore()
    }

    private fun drawBottle(canvas: Canvas, s: Float) {
        bodyPath.reset()
        bodyPath.moveTo(39f * s, 27f * s)
        bodyPath.lineTo(39f * s, 42f * s)
        bodyPath.cubicTo(37f * s, 47f * s, 23f * s, 51f * s, 16f * s, 65f * s)
        bodyPath.cubicTo(7f * s, 82f * s, 13f * s, 103f * s, 29f * s, 109f * s)
        bodyPath.cubicTo(42f * s, 114f * s, 58f * s, 114f * s, 71f * s, 109f * s)
        bodyPath.cubicTo(87f * s, 103f * s, 93f * s, 82f * s, 84f * s, 65f * s)
        bodyPath.cubicTo(77f * s, 51f * s, 63f * s, 47f * s, 61f * s, 42f * s)
        bodyPath.lineTo(61f * s, 27f * s)
        bodyPath.close()

        // Contact shadow grounds the bottle instead of leaving a floating flat icon.
        paint.shader = RadialGradient(
            50f * s, 114f * s, 37f * s,
            Color.parseColor("#8A000000"), Color.TRANSPARENT, Shader.TileMode.CLAMP
        )
        canvas.drawOval(12f * s, 108f * s, 88f * s, 119f * s, paint)
        paint.shader = null

        // Thick old glass: cool outer edge, warm transparent centre.
        paint.shader = LinearGradient(
            12f * s, 0f, 88f * s, 0f,
            intArrayOf(
                Color.parseColor("#C49A8055"),
                Color.parseColor("#33443F39"),
                Color.parseColor("#22F8EDCE"),
                Color.parseColor("#50332B22"),
                Color.parseColor("#C78E6638")
            ),
            floatArrayOf(0f, 0.18f, 0.42f, 0.78f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawPath(bodyPath, paint)
        paint.shader = null

        drawLiquid(canvas, s)

        // Interior refraction and a narrow glass rim remain visible above the liquid.
        canvas.save()
        canvas.clipPath(bodyPath)
        paint.shader = RadialGradient(
            39f * s, 66f * s, 47f * s,
            Color.parseColor("#32FFF8E4"), Color.parseColor("#00FFF8E4"), Shader.TileMode.CLAMP
        )
        canvas.drawPath(bodyPath, paint)
        paint.shader = null
        paint.shader = LinearGradient(
            0f, 0f, 100f * s, 0f,
            intArrayOf(Color.parseColor("#70FFF2D2"), Color.TRANSPARENT, Color.parseColor("#3A160E08")),
            floatArrayOf(0f, 0.32f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawPath(bodyPath, paint)
        paint.shader = null
        canvas.restore()

        strokePaint.strokeWidth = 3.2f * s
        strokePaint.color = Color.parseColor("#A832271C")
        canvas.drawPath(bodyPath, strokePaint)
        strokePaint.strokeWidth = 1.5f * s
        strokePaint.color = Color.parseColor("#D8D9B986")
        canvas.drawPath(bodyPath, strokePaint)

        // Left-side specular streaks: broad soft reflection plus a sharp glass edge.
        strokePaint.strokeWidth = 5f * s
        strokePaint.color = Color.parseColor("#28FFFDF2")
        canvas.drawPath(Path().apply {
            moveTo(29f * s, 54f * s)
            cubicTo(18f * s, 64f * s, 17f * s, 86f * s, 27f * s, 98f * s)
        }, strokePaint)
        strokePaint.strokeWidth = 1.8f * s
        strokePaint.color = Color.parseColor("#CFFFFDF2")
        canvas.drawPath(Path().apply {
            moveTo(28f * s, 56f * s)
            cubicTo(20f * s, 67f * s, 20f * s, 79f * s, 23f * s, 86f * s)
        }, strokePaint)
        strokePaint.strokeWidth = 1.3f * s
        strokePaint.color = Color.parseColor("#8CFFF3D5")
        canvas.drawPath(Path().apply {
            moveTo(77f * s, 58f * s)
            cubicTo(85f * s, 72f * s, 84f * s, 85f * s, 80f * s, 91f * s)
        }, strokePaint)

        drawCorkAndCollar(canvas, s)

        if (completed) {
            strokePaint.strokeWidth = 1.5f * s
            strokePaint.color = Color.parseColor("#E5FFE8AE")
            canvas.drawLine(79f * s, 32f * s, 79f * s, 42f * s, strokePaint)
            canvas.drawLine(74f * s, 37f * s, 84f * s, 37f * s, strokePaint)
            canvas.drawCircle(79f * s, 37f * s, 2f * s, strokePaint)
        }
    }

    private fun drawLiquid(canvas: Canvas, s: Float) {
        val level = if (completed) 1f else progress
        if (level <= 0.002f) return
        val bottom = 110f * s
        val top = bottom - (bottom - 30f * s) * level
        val amplitude = if (active && level in 0.02f..0.98f) 1.8f * s else 0.35f * s

        canvas.save()
        canvas.clipPath(bodyPath)
        liquidPath.reset()
        liquidPath.moveTo(0f, bottom + 3f * s)
        liquidPath.lineTo(0f, top)
        var x = 0f
        while (x <= 100f * s) {
            val y = top + sin(x / (12f * s) + phase) * amplitude
            liquidPath.lineTo(x, y)
            x += 2.5f * s
        }
        liquidPath.lineTo(100f * s, bottom + 3f * s)
        liquidPath.close()

        paint.shader = LinearGradient(
            0f, top, 0f, bottom,
            intArrayOf(mix(liquidColor, Color.WHITE, 0.24f), liquidColor, darken(liquidColor, 0.38f)),
            floatArrayOf(0f, 0.28f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawPath(liquidPath, paint)
        paint.shader = null

        // Liquid meniscus and transmitted light give the fill volume.
        paint.color = Color.parseColor("#AFFFFFFF")
        paint.style = Paint.Style.FILL
        rect.set(13f * s, top - 1.2f * s, 87f * s, top + 2.2f * s)
        canvas.drawOval(rect, paint)
        paint.shader = RadialGradient(
            40f * s, bottom - 9f * s, 34f * s,
            withAlpha(mix(liquidColor, Color.WHITE, 0.45f), 0.48f),
            Color.TRANSPARENT, Shader.TileMode.CLAMP
        )
        canvas.drawPath(liquidPath, paint)
        paint.shader = null

        if (active && level < 0.99f) drawBubbles(canvas, s, top, bottom)
        canvas.restore()
    }

    private fun drawBubbles(canvas: Canvas, s: Float, top: Float, bottom: Float) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 0.8f * s
        paint.color = Color.parseColor("#9CFFFAE5")
        repeat(7) { index ->
            val radius = (1.1f + (index * 7 % 12) / 10f) * s
            val bx = (29f + (index * 17 % 43)) * s
            val travel = max(bottom - top - 7f * s, 5f * s)
            val offset = ((index * 0.19f + phase / (Math.PI.toFloat() * 2f)) % 1f)
            val by = bottom - 4f * s - offset * travel
            if (by > top + radius) canvas.drawCircle(bx, by, radius, paint)
        }
        paint.style = Paint.Style.FILL
    }

    private fun drawCorkAndCollar(canvas: Canvas, s: Float) {
        paint.shader = LinearGradient(
            39f * s, 0f, 61f * s, 0f,
            intArrayOf(Color.parseColor("#5D3A21"), Color.parseColor("#B6844E"), Color.parseColor("#684125")),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(40f * s, 6f * s, 60f * s, 23f * s, 2.5f * s, 2.5f * s, paint)
        paint.shader = null
        strokePaint.strokeWidth = 0.8f * s
        strokePaint.color = Color.parseColor("#6A3D2319")
        for (x in intArrayOf(43, 48, 54, 58)) {
            canvas.drawLine(x * s, 9f * s, (x - 1) * s, 20f * s, strokePaint)
        }

        // Machined brass collar: dark lower edge, bright upper rim and recessed centre.
        paint.shader = LinearGradient(
            0f, 20f * s, 0f, 30f * s,
            intArrayOf(Color.parseColor("#F1D18A"), Color.parseColor("#A77835"), Color.parseColor("#4A2D13")),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(35f * s, 20f * s, 65f * s, 29f * s, 2.5f * s, 2.5f * s, paint)
        paint.shader = null
        strokePaint.strokeWidth = 1f * s
        strokePaint.color = Color.parseColor("#F7E1AA")
        canvas.drawLine(39f * s, 21.5f * s, 61f * s, 21.5f * s, strokePaint)
        strokePaint.color = Color.parseColor("#6C4820")
        canvas.drawLine(39f * s, 28f * s, 61f * s, 28f * s, strokePaint)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (active && visibility == VISIBLE) startWave()
    }

    override fun onDetachedFromWindow() {
        stopWave()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (!isAttachedToWindow) return
        if (active && visibility == VISIBLE) startWave() else stopWave()
    }

    private fun startWave() {
        if (waveAnimator?.isRunning == true) return
        waveAnimator = ValueAnimator.ofFloat(0f, Math.PI.toFloat() * 2f).apply {
            duration = 2400L
            interpolator = LinearInterpolator()
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopWave() {
        waveAnimator?.cancel()
        waveAnimator = null
    }

    private fun darken(color: Int, factor: Float): Int = Color.rgb(
        (Color.red(color) * factor).toInt(),
        (Color.green(color) * factor).toInt(),
        (Color.blue(color) * factor).toInt()
    )

    private fun mix(first: Int, second: Int, amount: Float): Int = Color.rgb(
        (Color.red(first) + (Color.red(second) - Color.red(first)) * amount).toInt(),
        (Color.green(first) + (Color.green(second) - Color.green(first)) * amount).toInt(),
        (Color.blue(first) + (Color.blue(second) - Color.blue(first)) * amount).toInt()
    )

    private fun withAlpha(color: Int, alpha: Float): Int = Color.argb(
        (alpha * 255).toInt(), Color.red(color), Color.green(color), Color.blue(color)
    )
}
