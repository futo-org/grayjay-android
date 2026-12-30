package com.futo.platformplayer.views.mobile

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout
import com.futo.platformplayer.R
import com.futo.platformplayer.dp

class TransferGridV2(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private val twoColumnWidth = 752.dp(resources) - 2 * resources.getDimensionPixelSize(R.dimen.v2_gutter)
    private val gap = 10.dp(resources)
    private var paired = false

    private val View.rowHeight: Int
        get() = measuredHeight + (layoutParams as LayoutParams).bottomMargin

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        paired = width >= twoColumnWidth && childCount > 1
        if (!paired) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            return
        }

        val firstWidth = (width - gap) / 2
        val height = rows { first, second, _ ->
            first.measureCard(if (second == null) width else firstWidth)
            second?.measureCard(width - gap - firstWidth)
        }
        setMeasuredDimension(width, resolveSize(height, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        if (!paired) {
            super.onLayout(changed, left, top, right, bottom)
            return
        }

        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        rows { first, second, y ->
            first.place(y, rtl)
            second?.place(y, !rtl)
        }
    }

    private inline fun rows(action: (View, View?, Int) -> Unit): Int {
        var y = 0
        var index = 0
        while (index < childCount) {
            val first = getChildAt(index++)
            if (first.visibility == GONE) continue
            while (index < childCount && getChildAt(index).visibility == GONE) index++
            val second = if (index < childCount) getChildAt(index++) else null
            action(first, second, y)
            y += maxOf(first.rowHeight, second?.rowHeight ?: 0)
        }
        return y
    }

    private fun View.measureCard(width: Int) {
        measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
    }

    private fun View.place(y: Int, alignRight: Boolean) {
        val x = if (alignRight) this@TransferGridV2.width - measuredWidth else 0
        layout(x, y, x + measuredWidth, y + measuredHeight)
    }
}
