package com.futo.platformplayer.views.mobile

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.DefaultTimeBar
import com.futo.platformplayer.R

@OptIn(UnstableApi::class)
class PlaybackTimeBarV2(context: Context, attrs: AttributeSet) : DefaultTimeBar(context, attrs) {
    private val track = WatchProgressV2(this)
    private val active = context.getColor(R.color.v2_accent)
    private val barHeight = resources.getDimensionPixelSize(R.dimen.v2_playback_track_height)
    private var total = 0L
    private var position = 0L

    var minimized = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    internal var inlineHandleVisible = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    // Both Media3 and the cast view already deliver their updates to this time bar.
    override fun setDuration(duration: Long) {
        total = duration
        super.setDuration(duration)
    }

    override fun setPosition(position: Long) {
        this.position = position
        super.setPosition(position)
    }

    override fun onDraw(canvas: Canvas) {
        if (!minimized) {
            super.onDraw(canvas)
            if (inlineHandleVisible || position <= 0L || position >= total) return

            // Match Media3's integer endpoint and centered track without covering the buffer.
            val end = ((width - paddingLeft - paddingRight) * position / total).toInt()
            if (end > 0) {
                val bottom = (height - barHeight) / 2 + barHeight
                track.drawGradient(canvas, (paddingLeft + end).toFloat(), bottom.toFloat(), barHeight)
            }
            return
        }
        val scale = if (total > 0) 1f / total else 0f
        track.draw(canvas, position * scale, active)
    }
}
