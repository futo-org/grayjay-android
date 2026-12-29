package com.futo.platformplayer.views.mobile

import android.content.Context
import android.util.AttributeSet
import android.widget.LinearLayout
import com.futo.platformplayer.R

class ReadingColumnV2(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private val maximumWidth = resources.getDimensionPixelSize(R.dimen.v2_reading_width)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec).coerceAtMost(maximumWidth)
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.getMode(widthMeasureSpec)), heightMeasureSpec)
    }
}
