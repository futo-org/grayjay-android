package com.futo.platformplayer.views.mobile

import android.graphics.Rect
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.MarginLayoutParams
import android.widget.ImageButton
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintSet.UNSET
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.DefaultTimeBar
import com.futo.platformplayer.R
import com.futo.platformplayer.dp

@OptIn(UnstableApi::class)
object PlaybackControlsV2 {
    fun style(detail: View) {
        val player = detail.findViewById<View>(R.id.videodetail_player)
        val inline = player.findViewById<View>(R.id.video_player_controller)
        val fullscreen = player.findViewById<View>(R.id.video_player_controller_fullscreen)
        player.findViewById<View>(R.id.layout_controls_background).setBackgroundResource(R.drawable.v2_player_shade)
        styleController(inline)
        styleController(fullscreen)

        val progress = detail.findViewById<View>(R.id.videodetail_progress)
        val panel = progress.parent as ViewGroup
        val track = progress.findViewById<PlaybackTimeBarV2>(androidx.media3.ui.R.id.exo_progress)
        styleTimeBar(track)
        track.hideScrubber(true)
        alignInlineHandle(panel, progress, inline.findViewById(R.id.time_progress), track)
        styleFullscreenHeader(panel, fullscreen)
        styleTimeBar(fullscreen.findViewById(R.id.time_progress))
    }

    private fun alignInlineHandle(container: ViewGroup, progress: View, handle: View, track: PlaybackTimeBarV2) {
        // The stationary track has no thumb padding. Only the interactive bar extends beyond the video.
        progress.updateLayoutParams<MarginLayoutParams> {
            leftMargin = 0
            rightMargin = 0
        }
        val overlay = handle.parent as ViewGroup
        val bounds = Rect()
        container.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            track.inlineHandleVisible = handle.isShown
            // The handle lives inside the fitted video, while the track is a sibling of the player.
            val inline = (progress.layoutParams as MarginLayoutParams).bottomMargin > 0
            handle.translationY = if (inline && handle.height > 0) {
                bounds.set(handle.left, handle.top, handle.right, handle.bottom)
                container.offsetDescendantRectToMyCoords(overlay, bounds)
                (progress.top + progress.height / 2 - bounds.centerY()).toFloat()
            } else 0f
        }
    }

    private fun styleFullscreenHeader(panel: View, controls: View) {
        val minimize = controls.findViewById<View>(R.id.button_minimize)
        val actions = controls.findViewById<View>(R.id.button_container)
        val edge = 10.dp(controls.resources)
        val top = 6.dp(controls.resources)
        val minTitleWidth = 80.dp(controls.resources)
        var stacked = false

        fun applyInsets(safe: Insets) {
            val left = maxOf(edge, safe.left)
            val right = maxOf(edge, safe.right)
            val y = maxOf(top, safe.top)
            val start = minimize.layoutParams as MarginLayoutParams
            val end = actions.layoutParams as MarginLayoutParams
            if (start.marginStart != left || start.topMargin != y) {
                minimize.updateLayoutParams<MarginLayoutParams> {
                    marginStart = left
                    topMargin = y
                }
            }
            if (end.rightMargin != right || end.topMargin != y) {
                actions.updateLayoutParams<MarginLayoutParams> {
                    rightMargin = right
                    topMargin = y
                }
            }
        }

        applyInsets(Insets.NONE)
        ViewCompat.setOnApplyWindowInsetsListener(panel) { _, insets ->
            val cutout = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.displayCutout())
            applyInsets(Insets.max(cutout, insets.getInsets(WindowInsetsCompat.Type.systemBars())))
            insets
        }

        controls.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            // Only the buttons determine the available space, so moving the labels cannot change the result.
            val narrow = actions.left - minimize.right < minTitleWidth
            if (narrow != stacked) {
                stacked = narrow
                positionFullscreenLabels(controls, stacked)
            }
        }
    }

    private fun positionFullscreenLabels(controls: View, stacked: Boolean) {
        for (id in intArrayOf(R.id.text_title, R.id.text_author)) {
            controls.findViewById<View>(id).updateLayoutParams<ConstraintLayout.LayoutParams> {
                leftToLeft = if (stacked) R.id.button_minimize else UNSET
                leftToRight = if (stacked) UNSET else R.id.button_minimize
                rightToRight = if (stacked) R.id.button_container else UNSET
                rightToLeft = if (stacked) UNSET else R.id.button_container
                if (id == R.id.text_title) {
                    topToTop = if (stacked) UNSET else R.id.button_minimize
                    topToBottom = if (stacked) R.id.button_container else UNSET
                }
            }
        }
    }

    private fun styleTimeBar(bar: DefaultTimeBar) {
        val accent = bar.context.getColor(R.color.v2_accent)
        bar.setPlayedColor(accent)
        bar.setScrubberColor(accent)
        bar.setBufferedColor(bar.context.getColor(R.color.v2_progress_buffered))
        bar.setUnplayedColor(bar.context.getColor(R.color.v2_progress_track))
    }

    private fun styleController(controls: View) {
        for (id in listOf(R.id.button_play, R.id.button_pause)) {
            val label = if (id == R.id.button_play) R.string.cd_button_play else R.string.cd_button_pause
            controls.findViewById<ImageButton>(id).apply {
                setBackgroundResource(R.drawable.v2_transport_touch)
                if (id == R.id.button_play) {
                    setPadding(12.dp(resources), paddingTop, 8.dp(resources), paddingBottom)
                }
                contentDescription = context.getString(label)
            }
        }

        controls.findViewById<TextView>(R.id.text_title)?.apply {
            ellipsize = TextUtils.TruncateAt.END
            textSize = 16f
        }
        controls.findViewById<TextView>(R.id.text_author)?.apply {
            ellipsize = TextUtils.TruncateAt.END
            textSize = 12f
        }
    }
}
