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
import android.view.animation.DecelerateInterpolator
import kotlin.math.min

/**
 * 成功率药剂液面圆表：圆形烧瓶腔内液面高度由真实统计数据驱动。
 * 颜色在构造时读取一次，不在 onDraw 中解析。
 */
class AlchemyGaugeView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    // ---- 材质色（构造时读取一次） ----
    private val brassLight = Color.parseColor("#F5D793")
    private val brassMid = Color.parseColor("#B68B4C")
    private val brassDeep = Color.parseColor("#493019")
    private val cavityDark = Color.parseColor("#211712")
    private val parchmentLight = Color.parseColor("#F6EBD1")
    private val parchmentMid = Color.parseColor("#D5BB8E")
    private val tickColor = Color.parseColor("#5B422A")
    private val liquidTopColor = Color.parseColor("#3FD9C9")
    private val liquidBottomColor = Color.parseColor("#1E8A80")
    private val liquidGloss = Color.parseColor("#66FFFFFF")
    private val labelInk = Color.parseColor("#FFF6E0")
    private val labelSub = Color.parseColor("#C9B48C")

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create(
            android.graphics.Typeface.SERIF, android.graphics.Typeface.BOLD
        )
    }
    private val cavityPath = Path()
    private val density = resources.displayMetrics.density
    private val arc = RectF()
    private var percent = 0
    private var displayed = 0f
    private var animator: ValueAnimator? = null

    fun setPercent(value: Int, animate: Boolean = true) {
        val target = value.coerceIn(0, 100)
        if (target == percent) return
        percent = target
        contentDescription = "成功率 $target%"
        animator?.cancel()
        if (!animate || !isAttachedToWindow) {
            displayed = target.toFloat()
            invalidate()
        } else {
            animator = ValueAnimator.ofFloat(displayed, target.toFloat()).apply {
                duration = 480L
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    displayed = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        val size = min(width.toFloat(), height.toFloat())
        val cx = width / 2f
        val cy = height / 2f
        val radius = size / 2f - 3f * density

        // 黄铜外圈
        paint.shader = RadialGradient(
            cx - radius * 0.35f, cy - radius * 0.4f, radius * 1.25f,
            intArrayOf(brassLight, brassMid, brassDeep),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy + density, radius, paint)
        paint.shader = null

        // 深色腔体 + 羊皮纸内衬
        paint.color = cavityDark
        canvas.drawCircle(cx, cy, radius * 0.84f, paint)
        paint.shader = RadialGradient(
            cx - radius * 0.2f, cy - radius * 0.25f, radius,
            parchmentLight, parchmentMid, Shader.TileMode.CLAMP
        )
        val innerR = radius * 0.75f
        canvas.drawCircle(cx, cy, innerR, paint)
        paint.shader = null

        // 圆形药液腔（裁剪）：液面高度 = 成功率
        cavityPath.reset()
        cavityPath.addCircle(cx, cy, innerR * 0.86f, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(cavityPath)

        val cavityR = innerR * 0.86f
        val liquidTopY = cy + cavityR - 2f * cavityR * displayed / 100f
        paint.shader = LinearGradient(
            0f, liquidTopY, 0f, cy + cavityR,
            liquidTopColor, liquidBottomColor, Shader.TileMode.CLAMP
        )
        canvas.drawRect(cx - innerR, liquidTopY, cx + innerR, cy + innerR, paint)
        paint.shader = null

        // 液面弯月高光
        stroke.strokeWidth = 2f * density
        stroke.color = liquidGloss
        arc.set(cx - cavityR, liquidTopY - cavityR * 0.05f, cx + cavityR, liquidTopY + cavityR * 0.06f)
        canvas.drawArc(arc, 180f, 180f, false, stroke)

        // 液体气泡
        paint.color = liquidGloss
        canvas.drawCircle(cx - cavityR * 0.3f, cy + cavityR * 0.35f, cavityR * 0.08f, paint)
        canvas.drawCircle(cx + cavityR * 0.3f, cy + cavityR * 0.55f, cavityR * 0.05f, paint)
        canvas.restoreToCount(save)

        // 黄铜刻度环
        arc.set(cx - radius * 0.82f, cy - radius * 0.82f, cx + radius * 0.82f, cy + radius * 0.82f)
        stroke.strokeWidth = 1.4f * density
        stroke.color = tickColor
        for (index in 0..11) {
            val sweep = if (index % 3 == 0) 5f else 3f
            canvas.drawArc(arc, 90f + index * 30f - sweep / 2f, sweep, false, stroke)
        }

        // 读数：百分比 + 成功率
        text.color = labelInk
        text.textSize = 13f * density
        canvas.drawText("$percent%", cx, cy - radius * 0.02f, text)
        text.typeface = android.graphics.Typeface.create(
            android.graphics.Typeface.DEFAULT, android.graphics.Typeface.NORMAL
        )
        text.color = labelSub
        text.textSize = 7.5f * density
        canvas.drawText("成功率", cx, cy + radius * 0.18f, text)
        text.typeface = android.graphics.Typeface.create(
            android.graphics.Typeface.SERIF, android.graphics.Typeface.BOLD
        )
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}
