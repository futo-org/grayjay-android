package com.futo.platformplayer.views.mobile

import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import androidx.core.graphics.withScale
import androidx.core.graphics.withTranslation
import com.futo.platformplayer.R
import org.xmlpull.v1.XmlPullParser

class PlaybackScrubberV2 : Drawable() {
    private lateinit var glow: Drawable
    private lateinit var handle: Drawable
    private var glowScaleY = 1f

    override fun inflate(res: Resources, parser: XmlPullParser, attrs: AttributeSet, theme: Resources.Theme?) {
        super.inflate(res, parser, attrs, theme)
        // Keep both gradients fixed at the origin so dragging reuses their shaders.
        handle = res.getDrawable(R.drawable.v2_playback_handle, theme).mutate().apply {
            val radius = intrinsicWidth / 2
            setBounds(-radius, -radius, radius, radius)
        }
        glow = res.getDrawable(R.drawable.v2_watch_tip, theme).mutate().apply {
            val radius = intrinsicHeight / 2
            setBounds(-intrinsicWidth + radius, -radius, radius, radius)
        }
        glowScaleY = handle.bounds.height().toFloat() / glow.bounds.height()
    }

    override fun canApplyTheme() = true

    override fun applyTheme(theme: Resources.Theme) {
        super.applyTheme(theme)
        glow.applyTheme(theme)
        handle.applyTheme(theme)
    }

    // Only the handle contributes to Media3's seek padding.
    override fun getIntrinsicWidth() = handle.intrinsicWidth
    override fun getIntrinsicHeight() = handle.intrinsicHeight

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        canvas.withTranslation(bounds.centerX().toFloat(), bounds.centerY().toFloat()) {
            if (bounds.width() != handle.bounds.width()) {
                val factor = bounds.width().toFloat() / handle.bounds.width()
                scale(factor, factor)
            }
            withScale(1.2f, glowScaleY) { glow.draw(this) }
            handle.draw(this)
        }
    }

    override fun setAlpha(alpha: Int) {
        glow.alpha = alpha
        handle.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        glow.colorFilter = colorFilter
        handle.colorFilter = colorFilter
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
