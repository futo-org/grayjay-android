package com.futo.platformplayer.views.mobile

import android.text.TextUtils
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.core.view.updateLayoutParams
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.DefaultTimeBar
import com.futo.platformplayer.R
import com.futo.platformplayer.dp

@OptIn(UnstableApi::class)
object PlaybackControlsV2 {
    fun style(detail: View) {
        val player = detail.findViewById<View>(R.id.videodetail_player)
        val fullscreen = player.findViewById<View>(R.id.video_player_controller_fullscreen)
        player.findViewById<View>(R.id.layout_controls_background).setBackgroundResource(R.drawable.v2_player_shade)
        styleController(player.findViewById(R.id.video_player_controller))
        styleController(fullscreen)
        detail.findViewById<View>(R.id.minimize_controls)?.let(::styleMiniPlayer)

        val progress = detail.findViewById<View>(R.id.videodetail_progress)
        styleTimeBar(progress.findViewById(androidx.media3.ui.R.id.exo_progress))
        styleTimeBar(fullscreen.findViewById(R.id.time_progress))
    }

    internal fun styleMiniPlayer(controls: View) {
        controls.findViewById<TextView>(R.id.videodetail_title_minimized).apply {
            includeFontPadding = false
            ellipsize = TextUtils.TruncateAt.END
            textSize = 13f
        }
        controls.findViewById<TextView>(R.id.videodetail_meta_minimized).apply {
            includeFontPadding = false
            ellipsize = TextUtils.TruncateAt.END
            textSize = 11f
            updateLayoutParams<LinearLayout.LayoutParams> { topMargin = 2.dp(resources) }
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
