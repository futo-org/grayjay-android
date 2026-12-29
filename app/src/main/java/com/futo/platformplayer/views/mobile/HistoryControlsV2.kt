package com.futo.platformplayer.views.mobile

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import com.futo.platformplayer.R

class HistoryControlsV2(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    override fun onFinishInflate() {
        super.onFinishInflate()
        val ranges = findViewById<View>(R.id.tags_text)
        val toggle = findViewById<View>(R.id.history_range_toggle)
        val chevron = findViewById<View>(R.id.history_range_chevron)

        fun showRanges(expanded: Boolean) {
            ranges.isVisible = expanded
            chevron.rotation = if (expanded) 180f else 0f
            val state = if (expanded) R.string.v2_expanded else R.string.v2_collapsed
            ViewCompat.setStateDescription(toggle, context.getString(state))
        }

        showRanges(false)
        toggle.setOnClickListener { showRanges(!ranges.isVisible) }
    }
}
