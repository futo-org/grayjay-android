package com.futo.platformplayer.views.mobile

import android.content.Context
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import androidx.core.view.updateLayoutParams
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.futo.platformplayer.R
import kotlin.math.ceil

class MoreMenuV2(context: Context, attrs: AttributeSet) : RecyclerView(context, attrs) {
    private val margin = resources.getDimensionPixelSize(R.dimen.v2_more_tile_margin)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = resources.getFont(R.font.inter_medium)
        textSize = resources.getDimensionPixelSize(R.dimen.v2_more_label_size).toFloat()
    }

    fun fitLabels(labels: List<Int>) {
        val gutter = resources.getDimensionPixelSize(R.dimen.v2_navigation_gutter)
        // Move the header and grid together, keeping the dismissible scrim full width.
        val offset = NavigationBarV2.startInset(resources, gutter) - gutter
        (parent as View).updateLayoutParams<ViewGroup.MarginLayoutParams> { marginStart = offset }
        val inset = (gutter - margin).coerceAtLeast(0)
        setPadding(inset, paddingTop, inset, paddingBottom)

        val words = labels.flatMap { resources.getString(it).split(' ') }
        val widest = words.maxOfOrNull { labelPaint.measureText(it) } ?: return
        val cellWidth = ceil(widest).toInt() + 2 * (margin + resources.getDimensionPixelSize(R.dimen.v2_more_label_margin))
        val panelWidth = resources.displayMetrics.widthPixels - offset
        val available = panelWidth - paddingLeft - paddingRight
        val panelWidthDp = resources.configuration.screenWidthDp - (offset / resources.displayMetrics.density).toInt()
        val tileWidth = if (NavigationBarV2.isWide(resources)) 84 else 90
        val maxColumns = (panelWidthDp / tileWidth).coerceIn(1, labels.size)
        (layoutManager as? GridLayoutManager)?.spanCount = (available / cellWidth).coerceIn(1, maxColumns)
    }
}
