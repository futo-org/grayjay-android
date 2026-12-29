package com.futo.platformplayer.views.mobile

import android.content.Context
import android.util.AttributeSet
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible

class OptionalLabelRowV2(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private lateinit var trailingLabel: TextView
    private var labeledWidth = 0

    override fun onFinishInflate() {
        super.onFinishInflate()
        trailingLabel = getChildAt(childCount - 1) as TextView
        // Reserve space for the controls before showing an optional localized label.
        val natural = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        super.onMeasure(natural, natural)
        labeledWidth = measuredWidth
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        trailingLabel.isVisible = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED ||
            MeasureSpec.getSize(widthMeasureSpec) >= labeledWidth
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
