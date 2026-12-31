package com.futo.platformplayer.views.mobile

import android.content.Context
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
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

    init {
        val gutter = resources.getDimensionPixelSize(R.dimen.v2_navigation_gutter)
        val inset = (gutter - margin).coerceAtLeast(0)
        setPadding(inset, paddingTop, inset, paddingBottom)
    }

    fun fitLabels(labels: List<Int>, maxColumns: Int) {
        val words = labels.flatMap { resources.getString(it).split(' ') }
        val widest = words.maxOfOrNull { labelPaint.measureText(it) } ?: return
        val cellWidth = ceil(widest).toInt() + 2 * (margin + resources.getDimensionPixelSize(R.dimen.v2_more_label_margin))
        val available = resources.displayMetrics.widthPixels - paddingLeft - paddingRight
        (layoutManager as? GridLayoutManager)?.spanCount = (available / cellWidth).coerceIn(1, maxColumns)
    }

    override fun onViewAdded(child: View) {
        super.onViewAdded(child)
        // The shared holder sets a fixed width. Let GridLayoutManager distribute every pixel across the row.
        child.layoutParams.width = ViewGroup.LayoutParams.MATCH_PARENT
    }
}
