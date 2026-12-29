package com.futo.platformplayer.views.video

import android.content.Context
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.widget.TextView
import androidx.annotation.Dimension
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.PlayerView
import androidx.media3.ui.TimeBar
import com.futo.platformplayer.R
import com.futo.platformplayer.Settings
import com.futo.platformplayer.constructs.Event1
import com.futo.platformplayer.logging.Logger
import com.futo.platformplayer.states.StatePlayer
import com.futo.platformplayer.video.PlayerManager
import com.futo.platformplayer.views.mobile.inflateMobileLayout

@UnstableApi
class FutoShortPlayer(context: Context, attrs: AttributeSet? = null) :
    FutoVideoPlayerBase(PLAYER_STATE_NAME, context, attrs) {

    companion object {
        private const val TAG = "FutoShortVideoPlayer"
        private const val PLAYER_STATE_NAME: String = "ShortPlayer"
    }

    private var playerAttached = false
    private val videoView: PlayerView
    private val progressBar: DefaultTimeBar
    private lateinit var player: PlayerManager
    private var scrubbing = false
    private val updateProgressAction = Runnable { updateProgressBar() }

    val onPlaybackStateChanged = Event1<Int>();

    private var playerEventListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_PLAYBACK_PARAMETERS_CHANGED
                )
            ) {
                updateProgressBar()
            }

            if (events.containsAny(Player.EVENT_PLAYBACK_STATE_CHANGED)) {
                onPlaybackStateChanged.emit(player.playbackState)
            }

            if (events.containsAny(Player.EVENT_IS_PLAYING_CHANGED)) {
                onPlayChanged.emit(player.isPlaying)
            }
        }
    }

    init {
        inflateMobileLayout(R.layout.view_short_player, R.layout.view_short_player_v2)
        videoView = findViewById(R.id.short_player_view)
        progressBar = findViewById(R.id.short_player_progress_bar)
        val textWaitingForConnection = findViewById<TextView>(R.id.text_waiting_for_connection)
        onWaitingForConnectionChanged.subscribe { textWaitingForConnection.visibility = if (it) VISIBLE else GONE }

        if(Settings.instance.playback.shortsFitVideo)
            videoView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT;
        else
            videoView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM;

        videoView.subtitleView?.setFixedTextSize(Dimension.SP, 18F);

        if (!isInEditMode) {
            player = StatePlayer.instance.getShortPlayerOrCreate(context)
            player.player.repeatMode = Player.REPEAT_MODE_ONE
        }

        progressBar.addListener(object : TimeBar.OnScrubListener {
            override fun onScrubStart(timeBar: TimeBar, position: Long) {
                scrubbing = true
                removeCallbacks(updateProgressAction)
            }

            override fun onScrubMove(timeBar: TimeBar, position: Long) {}

            override fun onScrubStop(timeBar: TimeBar, position: Long, canceled: Boolean) {
                scrubbing = false
                if (!canceled && playerAttached) {
                    seekTo(position)
                }
                updateProgressBar()
            }
        })
    }

    private fun updateProgressBar() {
        removeCallbacks(updateProgressAction)
        if (!playerAttached || !isAttachedToWindow || scrubbing) {
            return
        }

        val exoPlayer = player.player
        setProgressBarDuration(exoPlayer.duration.coerceAtLeast(0))
        progressBar.setPosition(exoPlayer.currentPosition)

        // Playback progress must not depend on the system animator duration scale.
        if (exoPlayer.isPlaying) {
            postOnAnimation(updateProgressAction)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateProgressBar()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(updateProgressAction)
        scrubbing = false
        super.onDetachedFromWindow()
    }

    fun setProgressBarDuration(duration: Long) {
        progressBar.setDuration(duration)
    }

    /**
     * Attaches this short player instance to the exo player instance for shorts
     */
    fun attach() {
        // connect the exo player for shorts to the view for this instance
        player.attach(videoView, PLAYER_STATE_NAME)

        // direct the base player what exo player instance to use
        changePlayer(player)

        playerAttached = true

        player.player.addListener(playerEventListener)
        updateProgressBar()
    }

    fun detach() {
        cancelRecovery()
        playerAttached = false
        scrubbing = false
        removeCallbacks(updateProgressAction)
        player.player.removeListener(playerEventListener)
        player.detach()
    }

    @OptIn(UnstableApi::class)
    fun setArtwork(drawable: Drawable?) {
        if (drawable != null) {
            videoView.artworkDisplayMode = PlayerView.ARTWORK_DISPLAY_MODE_FILL
            videoView.defaultArtwork = drawable
        } else {
            videoView.artworkDisplayMode = PlayerView.ARTWORK_DISPLAY_MODE_OFF
            videoView.defaultArtwork = null
        }
    }

    fun getPlaybackRate(): Float {
        return exoPlayer?.player?.playbackParameters?.speed ?: 1.0f
    }

    fun setPlaybackRate(playbackRate: Float) {
        val exoPlayer = exoPlayer?.player
        Logger.i(TAG, "setPlaybackRate playbackRate=$playbackRate exoPlayer=${exoPlayer}")

        val param = PlaybackParameters(playbackRate)
        exoPlayer?.playbackParameters = param
    }
}
