package com.futo.platformplayer.upscaler

import android.app.ActivityManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.MainThread
import androidx.media3.common.ColorInfo
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.futo.platformplayer.R
import com.futo.platformplayer.UIDialogs
import com.futo.platformplayer.constructs.Event0
import com.futo.platformplayer.logging.Logger

@UnstableApi
@MainThread
class PlayerUpscaler(context: Context) : Player.Listener {
    private val context = context.applicationContext
    private val preferences = this.context.getSharedPreferences("upscaler", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var run: UpscalerRun? = null
    private var generation = 0
    private val startupTimeout = Runnable {
        if (run != null && statusResource == R.string.upscaler_starting && player?.isPlaying == true) {
            Logger.w("PlayerUpscaler", "No upscaled frame was produced before the startup deadline")
            reject(R.string.upscaler_startup_timeout)
        }
    }

    var selectedModel = UpscalerModel.fromId(preferences.getString("model", null))
        private set
    val isEnabled: Boolean get() = run != null
    var statusResource = R.string.upscaler_off
        private set

    val onChanged = Event0()

    fun attach(player: ExoPlayer?) {
        if (this.player === player) return
        detach()
        this.player = player
        player?.addListener(this)
    }

    fun detach() {
        disable(R.string.upscaler_off)
        player?.removeListener(this)
        player = null
    }

    fun selectModel(model: UpscalerModel) {
        if (selectedModel == model) return
        val restart = isEnabled
        if (restart) disable(R.string.upscaler_off, clearEffects = false)
        selectedModel = model
        preferences.edit().putString("model", model.id).apply()
        onChanged.emit()
        if (restart) setEnabled(true)
    }

    fun setEnabled(enabled: Boolean) {
        if (!enabled) {
            disable(R.string.upscaler_off)
            return
        }
        if (run != null) return
        val currentPlayer = player ?: return
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        if (activityManager.deviceConfigurationInfo.reqGlEsVersion < 0x30001) {
            reject(R.string.upscaler_gpu_unavailable)
            return
        }
        if (!supportsCurrentVideo()) return
        val id = ++generation
        val newRun = UpscalerRun(
            onActive = {
                handler.post {
                    if (generation == id && run != null) updateStatus(R.string.upscaler_active)
                }
            },
            onLagging = {
                handler.post {
                    if (generation == id && run != null && !downgradeRestoration()) {
                        updateStatus(R.string.upscaler_lagging)
                    }
                }
            },
            onStarting = {
                handler.post {
                    if (generation == id && run != null) {
                        updateStatus(R.string.upscaler_starting)
                        onIsPlayingChanged(player?.isPlaying == true)
                    }
                }
            },
            onFailure = { reason, error ->
                handler.post {
                    if (generation == id && run != null) {
                        if (reason == R.string.upscaler_too_slow && downgradeRestoration()) return@post
                        Logger.w("PlayerUpscaler", "Upscaling disabled: ${error?.message ?: context.getString(reason)}")
                        reject(reason)
                    }
                }
            }
        )
        run = newRun
        updateBudget()
        updateStatus(R.string.upscaler_starting)
        try {
            val effect = when (selectedModel) {
                UpscalerModel.FSR_1 -> FsrEffect(newRun)
                else -> QuickSrEffect(checkNotNull(selectedModel.definition), newRun)
            }
            currentPlayer.setVideoEffects(listOf(effect))
            onIsPlayingChanged(currentPlayer.isPlaying)
        } catch (error: RuntimeException) {
            Logger.w("PlayerUpscaler", "Cannot enable upscaling: ${error.message}")
            reject(R.string.upscaler_gpu_unavailable)
        }
    }

    override fun onTracksChanged(tracks: Tracks) {
        if (isEnabled) {
            supportsCurrentVideo()
            updateBudget()
        }
    }

    override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) = updateBudget()

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        handler.removeCallbacks(startupTimeout)
        if (isPlaying && run != null && statusResource == R.string.upscaler_starting) {
            handler.postDelayed(startupTimeout, 30_000)
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED) disable(R.string.upscaler_off)
    }

    override fun onPlayerError(error: PlaybackException) {
        if (isEnabled && (error.errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED)) {
            val currentPlayer = player ?: return
            reject(R.string.upscaler_gpu_unavailable)
            currentPlayer.prepare()
        }
    }

    private fun downgradeRestoration(): Boolean {
        if (selectedModel != UpscalerModel.DEH264_FSR) return false
        selectModel(UpscalerModel.DEH264)
        UIDialogs.toast(context, context.getString(R.string.upscaler_deh264_downgraded))
        return true
    }

    private fun supportsCurrentVideo(): Boolean {
        val currentPlayer = player ?: return false
        val formats = currentPlayer.currentTracks.groups.filter { it.isSelected }
            .flatMap { group -> (0 until group.length).filter { group.isTrackSelected(it) }.map { group.getTrackFormat(it) } }
        if (formats.any { it.drmInitData != null }) {
            reject(R.string.upscaler_protected_video)
            return false
        }
        if (formats.any { ColorInfo.isTransferHdr(it.colorInfo) }) {
            reject(R.string.upscaler_sdr_only)
            return false
        }
        return true
    }

    private fun updateBudget() {
        run?.frameBudgetNs = FrameBudget.forPlayback(
            player?.videoFormat?.frameRate ?: 30f,
            player?.playbackParameters?.speed ?: 1f
        )
    }

    private fun disable(reason: Int, clearEffects: Boolean = true) {
        handler.removeCallbacks(startupTimeout)
        ++generation
        val previous = run
        run = null
        previous?.enabled = false
        if (previous != null && clearEffects) player?.setVideoEffects(emptyList())
        updateStatus(reason)
    }

    private fun reject(reason: Int) {
        disable(reason)
        UIDialogs.toast(context, context.getString(reason))
    }

    private fun updateStatus(status: Int) {
        if (status != R.string.upscaler_starting) handler.removeCallbacks(startupTimeout)
        statusResource = status
        onChanged.emit()
    }
}
