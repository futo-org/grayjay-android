package com.futo.platformplayer.views.mobile

import android.view.View
import android.view.ViewGroup
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePaddingRelative
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.futo.platformplayer.R
import com.futo.platformplayer.dp

object MobileGridV2 {
    private const val ALBUM_HALF_GAP_DP = 4

    fun directory(list: RecyclerView) = grid(list, 360)
    fun cards(list: RecyclerView) = grid(list, 176, minimum = 2)
    fun avatars(list: RecyclerView) = grid(list, 88)
    fun groupImages(list: RecyclerView) = grid(list, 84)
    fun playlists(list: RecyclerView) = grid(list, 360, maximum = 2)

    fun albums(list: RecyclerView): GridLayoutManager {
        val inset = list.resources.getDimensionPixelSize(R.dimen.v2_row_gutter) - ALBUM_HALF_GAP_DP.dp(list.resources)
        list.updatePaddingRelative(start = inset, end = inset)
        val cellWidth = if (list.resources.configuration.smallestScreenWidthDp >= 600) 144 else 94
        return grid(list, cellWidth)
    }

    fun albumTile(tile: View) {
        val inset = ALBUM_HALF_GAP_DP.dp(tile.resources)
        tile.updateLayoutParams<ViewGroup.MarginLayoutParams> {
            width = ViewGroup.LayoutParams.MATCH_PARENT
            marginStart = inset
            marginEnd = inset
        }
    }

    fun downloads(list: RecyclerView): GridLayoutManager {
        val manager = grid(list, 420, maximum = 2)
        manager.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int) = if (position == 0) manager.spanCount else 1
        }
        return manager
    }

    private fun grid(
        list: RecyclerView,
        cellWidthDp: Int,
        minimum: Int = 1,
        maximum: Int = Int.MAX_VALUE
    ): GridLayoutManager {
        val density = list.resources.displayMetrics.density
        fun columns(width: Int): Int {
            val available = width - list.paddingStart - list.paddingEnd
            return (available / (density * cellWidthDp)).toInt().coerceIn(minimum, maximum)
        }

        val initial = list.width.takeIf { it > 0 } ?: (list.resources.configuration.screenWidthDp * density).toInt()
        return object : GridLayoutManager(list.context, columns(initial)) {
            override fun onMeasure(recycler: RecyclerView.Recycler, state: RecyclerView.State, widthSpec: Int, heightSpec: Int) {
                val width = View.MeasureSpec.getSize(widthSpec)
                if (width > 0 && View.MeasureSpec.getMode(widthSpec) != View.MeasureSpec.UNSPECIFIED)
                    spanCount = columns(width)
                super.onMeasure(recycler, state, widthSpec, heightSpec)
            }
        }
    }
}
