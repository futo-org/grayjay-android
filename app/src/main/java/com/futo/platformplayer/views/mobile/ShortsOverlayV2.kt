package com.futo.platformplayer.views.mobile

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.futo.platformplayer.R

class ShortsOverlayV2(context: Context, attrs: AttributeSet) : FrameLayout(context, attrs) {
    private lateinit var actions: LinearLayout

    override fun onFinishInflate() {
        super.onFinishInflate()
        actions = findViewById(R.id.buttons_section)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val horizontal = width > height && width >= 520 * resources.displayMetrics.density
        actions.orientation = if (horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        actions.gravity = Gravity.TOP or (if (horizontal) Gravity.START else Gravity.CENTER_HORIZONTAL)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
