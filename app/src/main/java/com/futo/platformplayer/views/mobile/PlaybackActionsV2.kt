package com.futo.platformplayer.views.mobile

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout
import com.futo.platformplayer.R

class PlaybackActionsV2(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private val gutter = resources.getDimensionPixelSize(R.dimen.v2_gutter)
    private val maxExpansion = resources.getDimensionPixelSize(R.dimen.v2_vote_max_expansion)
    private var expansion = 0

    override fun onFinishInflate() {
        super.onFinishInflate()
        val surface = findViewById<LinearLayout>(R.id.pill_rating_surface)
        surface.setBackgroundResource(R.drawable.v2_playback_action)
        surface.layoutParams.width = LayoutParams.MATCH_PARENT
        for (id in listOf(R.id.layout_like, R.id.layout_dislike)) {
            (surface.findViewById<View>(id).layoutParams as LayoutParams).weight = 1f
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        expansion = 0
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val votes = getChildAt(0)
        val buttons = getChildAt(1)
        if (votes.visibility == GONE || buttons.visibility == GONE || buttons.measuredWidth == 0) return

        // The vote margins match the inset on each action icon.
        val gap = measuredWidth - 2 * gutter - votes.measuredWidth - buttons.measuredWidth
        if (gap in 1..maxExpansion) {
            expansion = gap
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

    override fun measureChildWithMargins(child: View, parentWidthSpec: Int, widthUsed: Int, parentHeightSpec: Int, heightUsed: Int) {
        if (expansion > 0 && child.id == R.id.videodetail_rating) {
            child.measure(
                MeasureSpec.makeMeasureSpec(child.measuredWidth + expansion, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(child.measuredHeight, MeasureSpec.EXACTLY)
            )
        } else {
            // Preserve the original width used to decide which actions fit before More.
            super.measureChildWithMargins(child, parentWidthSpec, widthUsed - expansion, parentHeightSpec, heightUsed)
        }
    }
}
