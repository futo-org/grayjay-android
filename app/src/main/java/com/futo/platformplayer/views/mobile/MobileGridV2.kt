package com.futo.platformplayer.views.mobile

import android.content.Context
import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePaddingRelative
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.futo.platformplayer.R
import com.futo.platformplayer.dp
import com.futo.platformplayer.views.FeedStyle
import com.futo.platformplayer.views.adapters.feedtypes.PreviewContentListAdapter
import kotlin.math.roundToInt

object MobileGridV2 {
    private const val ALBUM_HALF_GAP_DP = 4

    fun supportsPanes(config: Configuration) = config.smallestScreenWidthDp >= 600 && config.screenWidthDp >= 700

    fun feedColumns(context: Context, style: FeedStyle?): Int {
        val config = context.resources.configuration
        if (style == FeedStyle.THUMBNAIL && useThumbnailGrid(context))
            return (config.screenWidthDp / 380).coerceAtLeast(2)
        return (config.screenWidthDp / context.resources.getInteger(R.integer.column_width_dp)).coerceAtLeast(1)
    }

    fun attachThumbnailFeed(list: RecyclerView) {
        if (!list.context.usesMobileV2 || (list.adapter as? PreviewContentListAdapter)?.isThumbnailFeed != true) return
        updateFeed(list, FeedStyle.THUMBNAIL)
        list.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            // Changing holder types during layout can leave the old cards until the next scroll.
            if (right - left != oldRight - oldLeft) list.post { updateFeed(list, FeedStyle.THUMBNAIL) }
        }
    }

    fun updateFeed(list: RecyclerView, style: FeedStyle?) {
        val manager = list.layoutManager as? GridLayoutManager ?: return
        val adapter = list.adapter as? PreviewContentListAdapter
        val wideFeed = style == FeedStyle.THUMBNAIL && useThumbnailGrid(list.context)
        val width = if (list.width > 0) (list.width / list.resources.displayMetrics.density).roundToInt()
            else list.resources.configuration.screenWidthDp
        if (adapter?.isThumbnailFeed != true || !wideFeed || width < 700) {
            if (manager.spanSizeLookup is ThumbnailSpans) {
                manager.spanSizeLookup = GridLayoutManager.DefaultSpanSizeLookup()
                thumbnailPadding(list, false)
                adapter?.thumbnailGrid = false
            }
            manager.spanCount = if (wideFeed && width < 700) 1 else feedColumns(list.context, style)
            return
        }

        thumbnailPadding(list, true)
        val insets = (list.paddingStart + list.paddingEnd) / list.resources.displayMetrics.density
        val cards = ((width - insets.roundToInt()) / 260).coerceIn(2, 5)
        val rows = (width / 380).coerceAtLeast(2)
        val current = manager.spanSizeLookup as? ThumbnailSpans
        if (current?.cards != cards || current.rows != rows || current.adapter !== adapter) {
            manager.spanSizeLookup = ThumbnailSpans(adapter, cards, rows)
            manager.spanCount = cards * rows
        }
        adapter.thumbnailGrid = true
    }

    private fun useThumbnailGrid(context: Context) = supportsPanes(context.resources.configuration) && context.usesMobileV2

    private fun thumbnailPadding(list: RecyclerView, grid: Boolean) {
        val inset = if (grid) list.resources.getDimensionPixelSize(R.dimen.v2_grid_inset) else 0
        val top = if (grid) list.resources.getDimensionPixelSize(R.dimen.v2_grid_gap_half) else 0
        if (list.paddingStart != inset || list.paddingTop != top)
            list.updatePaddingRelative(start = inset, end = inset, top = top)
    }

    // Share a span unit so posts, playlists and other horizontal rows keep their original width.
    private class ThumbnailSpans(val adapter: PreviewContentListAdapter, val cards: Int, val rows: Int) : GridLayoutManager.SpanSizeLookup() {
        init {
            isSpanIndexCacheEnabled = true
            isSpanGroupIndexCacheEnabled = true
        }

        override fun getSpanSize(position: Int) = when (adapter.getItemViewType(position)) {
            -1 -> cards * rows
            R.layout.list_video_grid_v2, R.layout.list_placeholder_preview_v2 -> rows
            else -> cards
        }
    }

    fun directory(list: RecyclerView) = grid(list, 360)
    fun cards(list: RecyclerView) = grid(list, 176, minimum = 2)
    fun avatars(list: RecyclerView) = grid(list, 88)
    fun groupImages(list: RecyclerView) = grid(list, 84)
    fun playlists(list: RecyclerView) = grid(list, 360, maximum = 2, tabletCellWidthDp = 350)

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
        val manager = grid(list, 420, maximum = 2, tabletCellWidthDp = 332)
        manager.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int) = if (position == 0) manager.spanCount else 1
        }
        return manager
    }

    private fun grid(list: RecyclerView, cellWidthDp: Int, minimum: Int = 1, maximum: Int = Int.MAX_VALUE, tabletCellWidthDp: Int? = null): GridLayoutManager {
        val density = list.resources.displayMetrics.density
        fun columns(width: Int): Int {
            val available = width - list.paddingStart - list.paddingEnd
            if (tabletCellWidthDp != null && supportsPanes(list.resources.configuration))
                return (available / (density * tabletCellWidthDp)).toInt().coerceIn(1, 3)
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
