package com.futo.platformplayer.views.mobile

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.futo.platformplayer.R

class FeedBadgeV2(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private lateinit var platform: ImageView
    private lateinit var duration: View
    private lateinit var label: View
    private lateinit var live: View
    private var iconGap = 0

    override fun onFinishInflate() {
        super.onFinishInflate()
        platform = findViewById(R.id.thumbnail_platform)
        duration = findViewById(R.id.thumbnail_duration_container)
        label = findViewById(R.id.thumbnail_duration)
        live = findViewById(R.id.thumbnail_live_container)
        iconGap = (platform.layoutParams as LayoutParams).marginEnd
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Platform artwork can arrive after binding. Leave no empty slot while it is missing.
        val hasIcon = platform.drawable != null
        platform.isVisible = hasIcon
        val hasTime = duration.isVisible && label.isVisible
        val text = label.layoutParams as LayoutParams
        val icon = platform.layoutParams as LayoutParams
        val gap = if (hasTime) iconGap else icon.marginStart
        if (icon.marginEnd != gap) {
            icon.marginEnd = gap
            icon.resolveLayoutDirection(layoutDirection)
        }
        icon.topMargin = if (!hasTime && !live.isVisible) text.topMargin else 0
        icon.bottomMargin = icon.topMargin
        val start = if (hasTime && !hasIcon) text.marginEnd else 0
        if (paddingStart != start) setPaddingRelative(start, 0, 0, 0)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
