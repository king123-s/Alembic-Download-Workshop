package com.example.downloadmanager.ui.settings

import android.content.Context
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.downloadmanager.R

/** Joined brass minus/readout/plus control used for numeric settings. */
class BrassStepperView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    private val density = resources.displayMetrics.density
    private val minus = TextView(context)
    private val value = TextView(context)
    private val plus = TextView(context)
    private var minusAction: (() -> Unit)? = null
    private var plusAction: (() -> Unit)? = null

    var valueText: CharSequence
        get() = value.text
        set(text) { value.text = text }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(3), dp(3), dp(3), dp(3))
        background = ContextCompat.getDrawable(context, R.drawable.bg_stepper_housing)
        elevation = dp(2).toFloat()

        minus.apply {
            text = "−"
            textSize = 21f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(0xFFFFE6AC.toInt())
            contentDescription = context.getString(R.string.setting_stepper_decrease)
            background = ContextCompat.getDrawable(context, R.drawable.bg_stepper_button)
            isClickable = true
            setOnClickListener { minusAction?.invoke() }
        }
        value.apply {
            textSize = 14f
            typeface = Typeface.create("serif", Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(0xFF352315.toInt())
            background = ContextCompat.getDrawable(context, R.drawable.bg_stepper_readout)
            setPadding(dp(4), 0, dp(4), 0)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        plus.apply {
            text = "+"
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(0xFFFFE6AC.toInt())
            contentDescription = context.getString(R.string.setting_stepper_increase)
            background = ContextCompat.getDrawable(context, R.drawable.bg_stepper_button)
            isClickable = true
            setOnClickListener { plusAction?.invoke() }
        }

        addView(minus, LayoutParams(dp(30), LayoutParams.MATCH_PARENT))
        addView(value, LayoutParams(dp(58), LayoutParams.MATCH_PARENT).apply {
            marginStart = dp(2)
            marginEnd = dp(2)
        })
        addView(plus, LayoutParams(dp(30), LayoutParams.MATCH_PARENT))
    }

    fun setOnMinusClickListener(action: () -> Unit) { minusAction = action }
    fun setOnPlusClickListener(action: () -> Unit) { plusAction = action }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(dp(38), MeasureSpec.EXACTLY))
    }

    private fun dp(value: Int): Int = (value * density).toInt()
}
