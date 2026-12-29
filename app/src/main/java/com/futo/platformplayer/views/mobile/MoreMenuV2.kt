package com.futo.platformplayer.views.mobile

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.futo.platformplayer.R

class MoreMenuV2(context: Context, attrs: AttributeSet) : RecyclerView(context, attrs) {
    init {
        val gutter = resources.getDimensionPixelSize(R.dimen.v2_navigation_gutter)
        val margin = resources.getDimensionPixelSize(R.dimen.v2_more_tile_margin)
        val inset = (gutter - margin).coerceAtLeast(0)
        setPadding(inset, paddingTop, inset, paddingBottom)
    }

    override fun onViewAdded(child: View) {
        super.onViewAdded(child)
        // The shared holder sets a fixed width. Let GridLayoutManager distribute every pixel across the row.
        child.layoutParams.width = ViewGroup.LayoutParams.MATCH_PARENT
    }
}
