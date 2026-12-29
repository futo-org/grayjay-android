package com.futo.platformplayer.views.mobile

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.children
import androidx.core.view.doOnLayout
import com.futo.platformplayer.R
import com.futo.platformplayer.dp
import kotlin.math.ceil

class PlaybackRateBarV2(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private val stepWidth = 40.dp(resources)
    private var minimumPresetWidth = 0
    private var visibleCount = 0
    private lateinit var presets: LinearLayout
    private lateinit var scroll: HorizontalScrollView

    override fun onFinishInflate() {
        super.onFinishInflate()
        presets = findViewById(R.id.rate_presets)
        scroll = findViewById(R.id.rate_scroll)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec) - (childCount - 1) * stepWidth
        if (width > 0 && presets.childCount > 0) {
            // Fit a whole number of presets between the pinned minus and plus controls.
            visibleCount = (width / minimumPresetWidth).coerceIn(1, presets.childCount)
            for (i in 0 until presets.childCount) {
                val params = presets.getChildAt(i).layoutParams
                params.width = width * (i + 1) / visibleCount - width * i / visibleCount
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (changed) scrollToPreset(presets.children.firstOrNull { it.isSelected })
    }

    fun clearChoices() {
        minimumPresetWidth = 0
        presets.removeAllViews()
        for (i in childCount - 1 downTo 0) {
            if (getChildAt(i) !== scroll) removeViewAt(i)
        }
    }

    fun addChoice(button: LinearLayout, label: String) {
        val text = button.findViewById<TextView>(R.id.sheet_choice_label)
        if (label == "-" || label == "+") {
            text.textSize = 17f
            button.setBackgroundResource(R.drawable.v2_button)
            val index = if (label == "-") 0 else childCount
            addView(button, index, LayoutParams(stepWidth, LayoutParams.WRAP_CONTENT))
        } else {
            val content = ceil(text.paint.measureText(label)).toInt() + button.paddingLeft + button.paddingRight
            minimumPresetWidth = maxOf(minimumPresetWidth, button.minimumWidth, content)
            presets.addView(button)
        }
    }

    fun reveal(button: View?) {
        doOnLayout { scrollToPreset(button) }
    }

    private fun scrollToPreset(button: View?) {
        if (button == null || button.parent !== presets || visibleCount == 0) return
        val start = (presets.indexOfChild(button) - visibleCount / 2)
            .coerceIn(0, presets.childCount - visibleCount)
        val first = presets.getChildAt(start)
        val x = if (layoutDirection == LAYOUT_DIRECTION_RTL) first.right - scroll.width else first.left
        scroll.scrollTo(x, 0)
    }
}
