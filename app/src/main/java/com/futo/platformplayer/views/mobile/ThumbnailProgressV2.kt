package com.futo.platformplayer.views.mobile

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import androidx.core.content.res.use
import androidx.core.graphics.withTranslation
import com.futo.platformplayer.R
import com.futo.platformplayer.views.others.ProgressBar
import kotlin.math.roundToInt

class ThumbnailFrameV2(context: Context, attrs: AttributeSet) : FrameLayout(context, attrs) {
    init {
        // Android versions before 12 ignore clipToOutline in XML.
        clipToOutline = true
    }
}

class ThumbnailProgressV2(context: Context, attrs: AttributeSet) : ProgressBar(context, attrs) {
    private val track = WatchProgressV2(this, thumbnail = true)

    var showOuterGlow = context.obtainStyledAttributes(attrs, R.styleable.ThumbnailProgressV2).use {
        it.getBoolean(R.styleable.ThumbnailProgressV2_showOuterGlow, true)
    }
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        track.draw(canvas, progress, activeColor, inactiveColor, showOuterGlow)
    }
}

internal class WatchProgressV2(private val view: View, private val thumbnail: Boolean = false) {
    private val paint = Paint()
    private val thickness = view.resources.getDimensionPixelSize(R.dimen.v2_watch_bar_height)
    private val gradient by lazy(LazyThreadSafetyMode.NONE) {
        requireNotNull(view.context.getDrawable(R.drawable.v2_watch_gradient))
    }
    private val tip by lazy(LazyThreadSafetyMode.NONE) {
        // The mini player retains its original longer gradient and halo together.
        val drawable = if (thumbnail) R.drawable.v2_watch_halo else R.drawable.v2_watch_tip
        requireNotNull(view.context.getDrawable(drawable)).apply {
            val radius = intrinsicHeight / 2
            setBounds(-intrinsicWidth + radius, -radius, radius, radius)
        }
    }

    fun draw(
        canvas: Canvas,
        progress: Float,
        activeColor: Int,
        inactiveColor: Int = Color.TRANSPARENT,
        showOuterGlow: Boolean = true
    ) {
        val width = view.width.toFloat()
        val bottom = view.height.toFloat()
        val top = bottom - thickness
        val end = (width * progress.coerceIn(0f, 1f)).roundToInt().toFloat()

        // The parent outline clips the straight track and glow together.
        if (inactiveColor != Color.TRANSPARENT && end < width) {
            paint.color = inactiveColor
            canvas.drawRect(0f, top, width, bottom, paint)
        }
        if (end <= 0f) return

        paint.color = activeColor
        canvas.drawRect(0f, top, end, bottom, paint)
        if (end == width) return

        if (thumbnail) drawGradient(canvas, end, bottom, thickness)
        if (!showOuterGlow) return

        // Match the drawable's integer center even when the bar is an odd number of pixels high.
        canvas.withTranslation(end, bottom - thickness / 2) {
            scale(1.2f, 1f)
            tip.draw(this)
        }
    }

    fun drawGradient(canvas: Canvas, end: Float, bottom: Float, barHeight: Int) {
        val strip = gradient
        strip.setBounds(-strip.intrinsicWidth, -barHeight, 0, 0)
        canvas.withTranslation(end, bottom) { strip.draw(this) }
    }
}
