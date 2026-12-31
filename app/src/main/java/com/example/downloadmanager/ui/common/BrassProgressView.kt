package com.example.downloadmanager.ui.common

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View

/**
 * 黄铜管道式进度条（还原 alembic.html 的 .brass-tube-track / .brass-tube-fill）。
 *
 * - 轨道：纵向三段渐变凹槽 + 黄铜包边 + 内阴影
 * - 填充：由状态深色到药水色的横向渐变（linear-gradient(90deg, dark, color)）
 * - 顶部一条半透明白色高光线（::after）
 * - 不确定态：仅用 ValueAnimator 做一段低频往返扫动，确定态不重绘
 */
class BrassProgressView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val density = resources.displayMetrics.density

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f, 0f, 0f, 1f,
            intArrayOf(
                Color.parseColor("#3B2C1F"),
                Color.parseColor("#56422F"),
                Color.parseColor("#2D2118")
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        // 轨道高度未知时用 localMatrix 缩放，见 onDraw
    }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density
        color = Color.parseColor("#96703A")
    }
    private val innerShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = Color.parseColor("#4D000000")
    }
    private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#7AFFFFFF")
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val rect = RectF()
    private val gloss = RectF()

    private var progress = 0f // 当前绘制值，0..1
    private var targetProgress = 0f
    private var fillColor = Color.parseColor("#2EC4B6")

    // onDraw 用颜色 / Paint 缓存：颜色在构造时读取一次，不在绘制过程中解析
    private val collarColors = intArrayOf(
        Color.parseColor("#F0D18B"), Color.parseColor("#96703A"), Color.parseColor("#4A3218")
    )
    private val glossAmber = Color.parseColor("#9CFFF8E8")
    private val glossWhite = Color.parseColor("#7AFFFFFF")
    private val collarPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var indeterminate = false
    private var indeterminateOffset = 0f // 0..1，不确定态时填充段的起始位置

    private var sweep: android.animation.ValueAnimator? = null
    private var progressAnimator: android.animation.ValueAnimator? = null

    fun setProgress(percent: Int) {
        val value = percent.coerceIn(0, 100) / 100f
        indeterminate = false
        stopSweep()
        if (value == targetProgress) return
        targetProgress = value
        progressAnimator?.cancel()
        if (kotlin.math.abs(value - progress) < 0.015f || !isAttachedToWindow) {
            progress = value
            invalidate()
        } else {
            progressAnimator = android.animation.ValueAnimator.ofFloat(progress, value).apply {
                duration = 320L
                interpolator = android.view.animation.DecelerateInterpolator()
                addUpdateListener {
                    progress = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
    }

    fun setFillColor(color: Int) {
        if (color != fillColor) {
            fillColor = color
            invalidate()
        }
    }

    /** 不确定态：文件大小未知时显示一段缓慢往返扫动的填充 */
    fun setIndeterminate(flag: Boolean) {
        if (flag == indeterminate) return
        indeterminate = flag
        progressAnimator?.cancel()
        if (flag) startSweep() else stopSweep()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val r = h / 2f

        // 轨道（按实际高度缩放渐变）
        trackPaint.shader?.setLocalMatrix(
            android.graphics.Matrix().apply { setScale(1f, h) }
        )
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, r, r, trackPaint)

        // 填充段
        val segmentWidth: Float
        val start: Float
        if (indeterminate) {
            segmentWidth = w * INDETERMINATE_SEGMENT
            start = indeterminateOffset * (w - segmentWidth)
        } else {
            segmentWidth = (w * progress).coerceAtLeast(0f)
            start = 0f
        }
        if (segmentWidth > 0.5f) {
            val end = (start + segmentWidth).coerceAtMost(w)
            val fillHeight = h - 2f * density
            val top = density
            fillPaint.shader = LinearGradient(
                start, 0f, end, 0f,
                intArrayOf(darken(fillColor, 0.62f), fillColor),
                null, Shader.TileMode.CLAMP
            )
            rect.set(start, top, end, top + fillHeight)
            canvas.drawRoundRect(rect, r, r, fillPaint)
            fillPaint.shader = null

            // 顶部高光线
            val glossHeight = (2f * density).coerceAtMost(fillHeight / 3f)
            gloss.set(start + 2f * density, top + 1f * density, end - 2f * density, top + 1f * density + glossHeight)
            if (gloss.width() > 0f) {
                val gr = glossHeight / 2f
                canvas.drawRoundRect(gloss, gr, gr, glossPaint)
            }
        }

        // 内阴影与金属包边
        rect.set(0.75f, 0.75f, w - 0.75f, h - 0.75f)
        canvas.drawRoundRect(rect, r, r, innerShadowPaint)
        canvas.drawRoundRect(rect, r, r, rimPaint)

        // 两端黄铜套箍：让进度条读作一根有厚度的机械管，而非普通色条。
        val collarWidth = (3.5f * density).coerceAtMost(w / 12f)
        collarPaint.shader = LinearGradient(0f, 0f, 0f, h, collarColors, null, Shader.TileMode.CLAMP)
        rect.set(0f, 0f, collarWidth, h)
        canvas.drawRoundRect(rect, r, r, collarPaint)
        rect.set(w - collarWidth, 0f, w, h)
        canvas.drawRoundRect(rect, r, r, collarPaint)
        collarPaint.shader = null

        // 填充端部的药液反光，进度为零时不绘制伪状态。
        if (!indeterminate && progress > 0.005f) {
            val end = (w * progress).coerceIn(2f * density, w - collarWidth)
            glossPaint.color = glossAmber
            canvas.drawLine(end, 2f * density, end, h - 2f * density, glossPaint)
            glossPaint.color = glossWhite
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!indeterminate && progress != targetProgress) {
            progress = targetProgress
            invalidate()
        }
        if (indeterminate) startSweep()
    }

    override fun onDetachedFromWindow() {
        stopSweep()
        progressAnimator?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (isAttachedToWindow) {
            if (visibility != VISIBLE) stopSweep() else if (indeterminate) startSweep()
        }
    }

    private fun startSweep() {
        if (sweep?.isRunning == true) return
        val animator = android.animation.ValueAnimator.ofFloat(0f, 1f, 0f).apply {
            duration = 1800L
            repeatMode = android.animation.ValueAnimator.RESTART
            repeatCount = android.animation.ValueAnimator.INFINITE
            addUpdateListener {
                indeterminateOffset = it.animatedValue as Float
                invalidate()
            }
        }
        animator.start()
        sweep = animator
    }

    private fun stopSweep() {
        sweep?.cancel()
        sweep = null
    }

    private fun darken(color: Int, factor: Float): Int {
        val r = (Color.red(color) * factor).toInt()
        val g = (Color.green(color) * factor).toInt()
        val b = (Color.blue(color) * factor).toInt()
        return Color.rgb(r, g, b)
    }

    companion object {
        private const val INDETERMINATE_SEGMENT = 0.28f
    }
}

/**
 * 四角黄铜铆钉叠层（还原 alembic.html 的 .rivet）。
 * 以 match_parent 覆盖在卡片内容之上，自身不响应点击。
 */
class RivetView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private val size = 6f * density
    private val inset = 5f * density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#73000000")
    }
    private val brassColors = intArrayOf(
        Color.parseColor("#F5D793"), Color.parseColor("#B68B4C"), Color.parseColor("#5E421B")
    )

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // 裸 View 默认在 AT_MOST 下返回父容器全部可用高度，会把 wrap_content 弹窗撑满屏幕。
        setMeasuredDimension(
            resolveSize(0, widthMeasureSpec),
            resolveSize(0, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val cx = size / 2f
        val positions = floatArrayOf(
            inset + cx, inset + cx,           // 左上
            w - inset - cx, inset + cx,       // 右上
            inset + cx, h - inset - cx,      // 左下
            w - inset - cx, h - inset - cx   // 右下
        )
        var i = 0
        while (i < positions.size) {
            val x = positions[i]
            val y = positions[i + 1]
            // 投影
            canvas.drawCircle(x, y + density * 0.8f, cx, shadowPaint)
            // 径向黄铜：亮 → 中 → 暗
            paint.shader = android.graphics.RadialGradient(
                x - cx * 0.4f, y - cx * 0.4f, cx * 1.3f,
                brassColors,
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(x, y, cx, paint)
            paint.shader = null
            i += 2
        }
    }
}
