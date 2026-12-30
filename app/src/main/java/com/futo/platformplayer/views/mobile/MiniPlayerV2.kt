package com.futo.platformplayer.views.mobile

import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.updateLayoutParams
import com.futo.platformplayer.R
import com.futo.platformplayer.dp
import kotlin.math.roundToInt

internal class MiniPlayerV2(private val panel: View) {
    private val player = panel.findViewById<View>(R.id.videodetail_player)
    private val cast = panel.findViewById<View>(R.id.videodetail_cast)
    private val video = player.findViewById<View>(R.id.videoview_root)
    private val controlsBackground = video.findViewById<View>(R.id.layout_controls_background)
    private val controlsShade = controlsBackground.background
    private val castArtwork = cast.findViewById<View>(R.id.image_thumbnail)
    private val progress = panel.findViewById<View>(R.id.videodetail_progress)
    private val track = progress.findViewById<PlaybackTimeBarV2>(androidx.media3.ui.R.id.exo_progress)
    private val fullHeight = progress.layoutParams.height
    private val miniHeight = panel.resources.getDimensionPixelSize(R.dimen.v2_watch_progress_height)
    private val fullBackground = panel.background
    private val floatingBackground = panel.context.getDrawable(R.drawable.v2_mini_surface)
    private val previewWidth = panel.resources.getDimensionPixelSize(R.dimen.v2_mini_preview_width)
    private val videoFade = requireNotNull(panel.context.getDrawable(R.drawable.v2_mini_video_fade)).mutate()
    private val castFade = requireNotNull(panel.context.getDrawable(R.drawable.v2_mini_video_fade)).mutate()
    private var fraction = 0f

    init {
        fitLabels()
        panel.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (fraction > 0f && right - left != oldRight - oldLeft) updatePreview(right - left)
        }
    }

    fun setMinimizedFraction(value: Float) {
        if (value == fraction) return
        val floating = value > 0f
        if (floating != (fraction > 0f)) {
            panel.background = if (floating) floatingBackground else fullBackground
            panel.clipToOutline = floating
            // The inline shade ends 6dp above the bottom, leaving a bright strip on edge-to-edge video.
            controlsBackground.background = if (floating) null else controlsShade
            video.foreground = if (floating) videoFade else null
            castArtwork.foreground = if (floating) castFade else null
            track.minimized = floating
            progress.updateLayoutParams<ViewGroup.LayoutParams> {
                height = if (floating) miniHeight else fullHeight
            }
        }
        fraction = value
        videoFade.alpha = (255 * fraction).roundToInt()
        castFade.alpha = videoFade.alpha
        updatePreview(panel.width)
    }

    private fun fitLabels() {
        val controls = panel.findViewById<View>(R.id.minimize_controls)
        val title = controls.findViewById<TextView>(R.id.videodetail_title_minimized)
        val author = controls.findViewById<TextView>(R.id.videodetail_meta_minimized)
        val available = controls.layoutParams.height - 6.dp(panel.resources)
        val required = title.paint.fontMetricsInt.run { bottom - top } +
            author.paint.fontMetricsInt.run { bottom - top }
        if (required <= available) return

        // Keep both lines visible at large font scales without shrinking long titles to fit their width.
        val scale = available.toFloat() / required
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, title.textSize * scale)
        author.setTextSize(TypedValue.COMPLEX_UNIT_PX, author.textSize * scale)
    }

    private fun updatePreview(width: Int) {
        val end = ((width - previewWidth).coerceAtLeast(0) * fraction).roundToInt()
        player.setPaddingRelative(0, 0, end, 0)
        cast.setPaddingRelative(0, 0, end, 0)
    }
}
