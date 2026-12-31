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
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import com.example.downloadmanager.R

/** Small mechanical toggle: brass capsule rail and a luminous metal ball. */
class BrassSwitchView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private val showParchmentGrain =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) != Configuration.UI_MODE_NIGHT_YES
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val insetPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val grainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { alpha = 38 }
    private val grainShader by lazy {
        BitmapShader(
            BitmapFactory.decodeResource(resources, R.drawable.alchemy_oak_tile),
            Shader.TileMode.REPEAT,
            Shader.TileMode.REPEAT
        )
    }
    private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val track = RectF()
    private var changeListener: ((BrassSwitchView, Boolean) -> Unit)? = null

    var isChecked: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
            refreshDrawableState()
            changeListener?.invoke(this, value)
        }

    init {
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = "开关"
    }

    fun setOnCheckedChangeListener(listener: ((BrassSwitchView, Boolean) -> Unit)?) {
        changeListener = listener
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(resolveSize(dp(68f).toInt(), widthMeasureSpec), resolveSize(dp(44f).toInt(), heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val trackWidth = dp(56f)
        val trackHeight = dp(28f)
        val left = (width - trackWidth) / 2f
        val top = (height - trackHeight) / 2f
        track.set(left, top, left + trackWidth, top + trackHeight)

        trackPaint.shader = LinearGradient(
            0f, track.top, 0f, track.bottom,
            intArrayOf(Color.rgb(215, 183, 119), Color.rgb(105, 74, 39), Color.rgb(51, 35, 20)),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(track, trackHeight / 2f, trackHeight / 2f, trackPaint)
        ringPaint.color = Color.rgb(31, 21, 14)
        canvas.drawRoundRect(track, trackHeight / 2f, trackHeight / 2f, ringPaint)

        val inner = RectF(track).apply { inset(dp(3f), dp(3f)) }
        insetPaint.shader = LinearGradient(
            0f, inner.top, 0f, inner.bottom,
            intArrayOf(Color.rgb(22, 16, 12), Color.rgb(58, 42, 26), Color.rgb(27, 19, 13)),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(inner, inner.height() / 2f, inner.height() / 2f, insetPaint)
        if (showParchmentGrain) {
            grainPaint.shader = grainShader
            canvas.drawRoundRect(inner, inner.height() / 2f, inner.height() / 2f, grainPaint)
        }

        val centerY = height / 2f
        val knobX = if (isChecked) track.right - dp(15f) else track.left + dp(15f)
        if (isChecked) {
            glowPaint.shader = RadialGradient(
                track.left + dp(11f), centerY, dp(11f),
                intArrayOf(Color.argb(155, 255, 194, 91), Color.argb(0, 255, 194, 91)),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawCircle(track.left + dp(11f), centerY, dp(11f), glowPaint)
            canvas.drawCircle(track.left + dp(11f), centerY, dp(4.2f), Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(255, 205, 114)
            })
        }

        val radius = dp(10.5f)
        knobPaint.shader = RadialGradient(
            knobX - dp(3f), centerY - dp(3.5f), dp(18f),
            intArrayOf(Color.rgb(255, 238, 187), Color.rgb(196, 151, 82), Color.rgb(75, 49, 24)),
            floatArrayOf(0f, 0.64f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(knobX, centerY, radius + dp(2f), knobPaint)
        ringPaint.color = Color.rgb(236, 202, 129)
        ringPaint.strokeWidth = dp(1f)
        canvas.drawCircle(knobX, centerY, radius + dp(1.2f), ringPaint)
        ringPaint.color = Color.rgb(76, 50, 26)
        canvas.drawCircle(knobX, centerY, dp(6.6f), ringPaint)
        canvas.drawCircle(knobX, centerY, dp(1.2f), ringPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> return true
            MotionEvent.ACTION_UP -> {
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> return true
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        isChecked = !isChecked
        return true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.Switch"
        info.isCheckable = true
        info.isChecked = isChecked
    }

    private fun dp(value: Float): Float = value * density
}
