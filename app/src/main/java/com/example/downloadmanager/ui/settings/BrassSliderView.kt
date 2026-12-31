package com.example.downloadmanager.ui.settings

import android.content.Context
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import com.example.downloadmanager.R
import kotlin.math.roundToInt

/** Engraved brass tube slider with a coin-like thumb matching the workshop controls. */
class BrassSliderView @JvmOverloads constructor(
    context: Context,
    attrs: android.util.AttributeSet? = null
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private val showParchmentGrain =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) != Configuration.UI_MODE_NIGHT_YES
    private val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val grainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { alpha = 38 }
    private val grainShader by lazy {
        BitmapShader(
            BitmapFactory.decodeResource(resources, R.drawable.alchemy_oak_tile),
            Shader.TileMode.REPEAT,
            Shader.TileMode.REPEAT
        )
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = dp(1.1f) }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
    }
    private val screwPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val track = RectF()

    private var currentValue = 1f
    private var minValue = 1f
    private var maxValue = 16f
    private var stepSize = 1f
    private var tracking = false
    private var changeListener: ((BrassSliderView, Float, Boolean) -> Unit)? = null

    val value: Float get() = currentValue

    init {
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = "滑动调整数值"
    }

    fun addOnChangeListener(listener: (BrassSliderView, Float, Boolean) -> Unit) {
        changeListener = listener
    }

    fun setValue(value: Float, fromUser: Boolean = false) {
        val stepCount = ((value.coerceIn(minValue, maxValue) - minValue) / stepSize).roundToInt()
        val next = (minValue + stepCount * stepSize).coerceIn(minValue, maxValue)
        if (next != currentValue) {
            currentValue = next
            contentDescription = "滑动调整数值，当前 ${currentValue.toInt()}"
            invalidate()
            changeListener?.invoke(this, currentValue, fromUser)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredWidth = dp(260f).toInt()
        val desiredHeight = dp(48f).toInt()
        setMeasuredDimension(
            resolveSize(desiredWidth, widthMeasureSpec),
            resolveSize(desiredHeight, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val centerY = height / 2f
        val trackLeft = dp(13f)
        val trackRight = width - dp(13f)
        val trackHeight = dp(18f)
        track.set(trackLeft, centerY - trackHeight / 2f, trackRight, centerY + trackHeight / 2f)

        outerPaint.shader = LinearGradient(
            0f, track.top, 0f, track.bottom,
            intArrayOf(Color.rgb(227, 194, 132), Color.rgb(113, 78, 41), Color.rgb(44, 30, 18)),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(track, dp(10f), dp(10f), outerPaint)
        ringPaint.color = Color.rgb(31, 21, 14)
        canvas.drawRoundRect(track, dp(10f), dp(10f), ringPaint)

        val inner = RectF(track).apply { inset(dp(3f), dp(3f)) }
        innerPaint.shader = LinearGradient(
            0f, inner.top, 0f, inner.bottom,
            intArrayOf(Color.rgb(30, 22, 15), Color.rgb(83, 61, 36), Color.rgb(28, 20, 14)),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(inner, dp(7f), dp(7f), innerPaint)
        if (showParchmentGrain) {
            grainPaint.shader = grainShader
            canvas.drawRoundRect(inner, dp(7f), dp(7f), grainPaint)
        }

        val thumbMin = track.left + dp(7f)
        val thumbMax = track.right - dp(7f)
        val fraction = if (maxValue == minValue) 0f else (currentValue - minValue) / (maxValue - minValue)
        val thumbX = thumbMin + (thumbMax - thumbMin) * fraction
        val fill = RectF(inner.left, inner.top, thumbX.coerceAtLeast(inner.left), inner.bottom)
        fillPaint.shader = LinearGradient(
            0f, inner.top, 0f, inner.bottom,
            intArrayOf(Color.rgb(248, 221, 166), Color.rgb(197, 151, 81), Color.rgb(122, 84, 42)),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(fill, dp(6f), dp(6f), fillPaint)
        if (showParchmentGrain) {
            canvas.drawRoundRect(fill, dp(6f), dp(6f), grainPaint)
        }

        val tickCount = ((maxValue - minValue) / stepSize).roundToInt() + 1
        val tickTop = inner.top + dp(3.5f)
        val tickBottom = inner.bottom - dp(3.5f)
        for (index in 0 until tickCount) {
            val x = thumbMin + (thumbMax - thumbMin) * index / (tickCount - 1).coerceAtLeast(1)
            val tickValue = minValue + index * stepSize
            tickPaint.color = if (tickValue <= currentValue) Color.rgb(76, 52, 27) else Color.rgb(145, 110, 62)
            canvas.drawLine(x, tickTop, x, tickBottom, tickPaint)
        }

        val thumbRadius = dp(15f)
        thumbPaint.shader = RadialGradient(
            thumbX - dp(4f), centerY - dp(5f), thumbRadius * 1.65f,
            intArrayOf(Color.rgb(255, 237, 183), Color.rgb(185, 137, 66), Color.rgb(58, 39, 21)),
            floatArrayOf(0f, 0.67f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(thumbX, centerY, thumbRadius, thumbPaint)
        ringPaint.color = Color.rgb(238, 205, 135)
        ringPaint.strokeWidth = dp(1.4f)
        canvas.drawCircle(thumbX, centerY, thumbRadius - dp(0.8f), ringPaint)
        ringPaint.color = Color.rgb(77, 51, 26)
        ringPaint.strokeWidth = dp(1f)
        canvas.drawCircle(thumbX, centerY, dp(9.5f), ringPaint)

        screwPaint.color = Color.rgb(242, 211, 147)
        canvas.drawCircle(thumbX, centerY, dp(3.3f), screwPaint)
        screwPaint.color = Color.rgb(92, 61, 31)
        screwPaint.strokeWidth = dp(1f)
        canvas.drawLine(thumbX - dp(1.6f), centerY, thumbX + dp(1.6f), centerY, screwPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tracking = true
                parent?.requestDisallowInterceptTouchEvent(true)
                updateFromTouch(event.x)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (tracking) updateFromTouch(event.x)
                return tracking
            }
            MotionEvent.ACTION_UP -> {
                if (!tracking) return false
                updateFromTouch(event.x)
                tracking = false
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                tracking = false
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.SeekBar"
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(
            AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, minValue, maxValue, currentValue
        )
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
    }

    override fun performAccessibilityAction(action: Int, arguments: android.os.Bundle?): Boolean {
        return when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> {
                setValue(currentValue + stepSize, true)
                true
            }
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> {
                setValue(currentValue - stepSize, true)
                true
            }
            else -> super.performAccessibilityAction(action, arguments)
        }
    }

    private fun updateFromTouch(x: Float) {
        val left = dp(20f)
        val right = width - dp(20f)
        val fraction = ((x - left) / (right - left).coerceAtLeast(1f)).coerceIn(0f, 1f)
        setValue(minValue + fraction * (maxValue - minValue), true)
    }

    private fun dp(value: Float): Float = value * density
}
