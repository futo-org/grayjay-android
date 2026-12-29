package com.futo.platformplayer.views.mobile

import android.content.Context
import android.util.AttributeSet
import com.google.android.flexbox.FlexboxLayout

class VideoActionsV2(context: Context, attrs: AttributeSet) : FlexboxLayout(context, attrs) {
    override fun onRtlPropertiesChanged(layoutDirection: Int) {
        super.onRtlPropertiesChanged(layoutDirection)
        // The row can mirror without a change in size, so reflow the buttons even at the same width.
        requestLayout()
    }
}
