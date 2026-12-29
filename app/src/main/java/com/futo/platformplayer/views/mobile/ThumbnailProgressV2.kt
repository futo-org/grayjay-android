package com.futo.platformplayer.views.mobile

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import androidx.core.graphics.withTranslation
import com.futo.platformplayer.R
import com.futo.platformplayer.views.others.ProgressBar
import kotlin.math.roundToInt

class ThumbnailProgressV2(context: Context, attrs: AttributeSet) : ProgressBar(context, attrs) {
    private val paint = Paint()
    private val thickness = resources.getDimensionPixelSize(R.dimen.v2_watch_bar_height)
    private val tip by lazy(LazyThreadSafetyMode.NONE) {
        requireNotNull(context.getDrawable(R.drawable.v2_watch_tip)).apply {
            val radius = intrinsicHeight / 2
            setBounds(-intrinsicWidth + radius, -radius, radius, radius)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val width = width.toFloat()
        val bottom = height.toFloat()
        val top = bottom - thickness
        val end = (width * progress.coerceIn(0f, 1f)).roundToInt().toFloat()

        // The thumbnail's outline clips the straight track and the glow together.
        paint.color = if (end == width) activeColor else inactiveColor
        canvas.drawRect(0f, top, width, bottom, paint)
        if (end <= 0f || end == width) return

        paint.color = activeColor
        canvas.drawRect(0f, top, end, bottom, paint)
        // Match the drawable's integer center even when the bar is an odd number of pixels high.
        canvas.withTranslation(end, bottom - thickness / 2) {
            scale(1.2f, 1f)
            tip.draw(this)
        }
    }
}
