package com.futo.platformplayer.views.mobile

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.SystemClock
import android.view.View
import android.view.animation.LinearInterpolator
import com.futo.platformplayer.R
import java.text.NumberFormat

internal class FeedDownloadProgressV2(private val button: View) {
    private val dp = button.resources.displayMetrics.density
    private val track = button.context.getColor(R.color.v2_divider)
    private val accent = button.context.getColor(R.color.v2_accent)
    private val spinner = button.context.getColor(R.color.v2_text)
    private val format = NumberFormat.getPercentInstance()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * dp
        strokeCap = Paint.Cap.ROUND
    }
    private val bounds = RectF()
    private val outline = Path()
    private val measure = PathMeasure()
    private val segment = Path()
    private var start = 0f
    private var target = 0f
    private var changedAt = 0L
    private var angle = 0f
    private val rotation = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 1100
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            angle = it.animatedValue as Float
            button.invalidate()
        }
    }

    var percentage = ""
        private set

    fun setVisible(visible: Boolean) {
        if (visible && ValueAnimator.areAnimatorsEnabled()) {
            if (!rotation.isStarted) rotation.start()
        } else {
            rotation.cancel()
        }
    }

    fun setProgress(fraction: Double, animate: Boolean) {
        val bounded = if (fraction.isFinite()) fraction.coerceIn(0.0, 1.0) else 0.0
        percentage = format.format((bounded * 100).toInt() / 100.0)
        val next = bounded.toFloat()
        val now = SystemClock.uptimeMillis()
        start = if (animate && rotation.isRunning && next > target) current(now) else next
        target = next
        changedAt = now
        button.invalidate()
    }

    fun draw(canvas: Canvas) {
        val surface = (button.background as LayerDrawable).getDrawable(0) as GradientDrawable
        val rect = surface.bounds
        if (rect.isEmpty) return
        if (bounds.left != rect.left + dp || bounds.top != rect.top + dp ||
            bounds.right != rect.right - dp || bounds.bottom != rect.bottom - dp) {
            bounds.set(rect)
            bounds.inset(dp, dp)
            traceOutline(surface.cornerRadius - dp)
        }

        paint.color = track
        canvas.drawPath(outline, paint)
        segment.rewind()
        val progress = if (rotation.isRunning) current(SystemClock.uptimeMillis()) else target
        if (measure.getSegment(0f, measure.length * progress, segment, true)) {
            paint.color = accent
            canvas.drawPath(segment, paint)
        }
        val cx = bounds.centerX()
        val cy = bounds.centerY()
        val radius = 6.5f * dp
        paint.color = spinner
        canvas.drawArc(cx - radius, cy - radius, cx + radius, cy + radius, angle - 90f, 245f, false, paint)
    }

    private fun current(now: Long) =
        start + (target - start) * ((now - changedAt) / 180f).coerceIn(0f, 1f)

    // Start at twelve o'clock, then follow the rounded button clockwise.
    private fun traceOutline(radius: Float) = with(bounds) {
        val d = radius * 2
        outline.rewind()
        outline.moveTo(centerX(), top)
        outline.arcTo(right - d, top, right, top + d, -90f, 90f, false)
        outline.arcTo(right - d, bottom - d, right, bottom, 0f, 90f, false)
        outline.arcTo(left, bottom - d, left + d, bottom, 90f, 90f, false)
        outline.arcTo(left, top, left + d, top + d, 180f, 90f, false)
        outline.close()
        measure.setPath(outline, true)
    }
}
