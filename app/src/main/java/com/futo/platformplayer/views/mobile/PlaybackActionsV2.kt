package com.futo.platformplayer.views.mobile

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout
import com.futo.platformplayer.R
import com.futo.platformplayer.views.pills.RoundButton

class PlaybackActionsV2(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private val gutter = resources.getDimensionPixelSize(R.dimen.v2_gutter)
    private val maxExpansion = resources.getDimensionPixelSize(R.dimen.v2_vote_max_expansion)
    private var expansion = 0
    private var separation = 0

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
        separation = 0
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val votes = getChildAt(0)
        val buttons = getChildAt(1)

        // Keep More reachable even before the button group has populated its children.
        val margins = votes.layoutParams as LayoutParams
        val space = measuredWidth - paddingLeft - paddingRight - margins.leftMargin - margins.rightMargin - votes.measuredWidth
        val showBoth = votes.visibility != GONE && buttons.visibility != GONE
        val direction = if (showBoth && space < RoundButton.WIDTH) VERTICAL else HORIZONTAL
        if (orientation != direction) {
            orientation = direction
            (buttons.layoutParams as LayoutParams).topMargin = if (direction == VERTICAL) paddingStart else 0
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
        if (!showBoth || direction == VERTICAL || buttons.measuredWidth == 0) return

        // The vote margins match the inset on each action icon.
        val gap = measuredWidth - 2 * gutter - votes.measuredWidth - buttons.measuredWidth
        if (gap in 1..maxExpansion) {
            expansion = gap
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        } else if (gap > maxExpansion) {
            separation = gap / 2
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (separation == 0) return

        val offset = if (layoutDirection == LAYOUT_DIRECTION_RTL) -separation else separation
        getChildAt(0).offsetLeftAndRight(-offset)
        getChildAt(1).offsetLeftAndRight(offset)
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
