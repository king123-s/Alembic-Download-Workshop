package com.example.downloadmanager.ui.common

import android.view.View
import androidx.core.content.ContextCompat
import com.example.downloadmanager.R
import com.google.android.material.snackbar.Snackbar

/** 羊皮纸提示条：替代系统默认 Toast，可选锚定在 FAB / 底栏上方 */
fun View.notice(message: CharSequence, anchor: View? = null) {
    Snackbar.make(this, message, Snackbar.LENGTH_SHORT)
        .setBackgroundTint(ContextCompat.getColor(context, R.color.alchemy_parchment))
        .setTextColor(ContextCompat.getColor(context, R.color.alchemy_ink))
        .setAnchorView(anchor)
        .show()
}
