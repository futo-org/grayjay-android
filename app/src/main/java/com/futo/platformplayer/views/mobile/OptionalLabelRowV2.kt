package com.futo.platformplayer.views.mobile

import android.content.Context
import android.util.AttributeSet
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import com.futo.platformplayer.R

class OptionalLabelRowV2(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private lateinit var label: TextView
    private var labeledWidth = 0

    override fun onFinishInflate() {
        super.onFinishInflate()
        label = findViewById(R.id.v2_optional_label)
        // Reserve space for the controls before showing an optional localized label.
        val natural = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        super.onMeasure(natural, natural)
        labeledWidth = measuredWidth
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        label.isVisible = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED ||
            MeasureSpec.getSize(widthMeasureSpec) >= labeledWidth
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
