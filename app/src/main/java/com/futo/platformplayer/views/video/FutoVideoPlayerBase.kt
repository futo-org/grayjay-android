package com.futo.platformplayer.views.video

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.PowerManager
import android.os.SystemClock
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.RelativeLayout
import androidx.annotation.OptIn
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.lifecycle.coroutineScope
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.HttpMediaDrmCallback
import androidx.media3.exoplayer.drm.MediaDrmCallback
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistTracker
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.SingleSampleMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.futo.platformplayer.BuildConfig
import com.futo.platformplayer.Settings
import com.futo.platformplayer.UIDialogs
import com.futo.platformplayer.api.media.models.PlatformAuthorLink
import com.futo.platformplayer.api.media.models.chapters.IChapter
import com.futo.platformplayer.api.media.models.streams.VideoMuxedSourceDescriptor
import com.futo.platformplayer.api.media.models.streams.sources.IAudioSource
import com.futo.platformplayer.api.media.models.streams.sources.IAudioUrlSource
import com.futo.platformplayer.api.media.models.streams.sources.IAudioUrlWidevineSource
import com.futo.platformplayer.api.media.models.streams.sources.IDashManifestSource
import com.futo.platformplayer.api.media.models.streams.sources.IDashManifestWidevineSource
import com.futo.platformplayer.api.media.models.streams.sources.IHLSManifestAudioSource
import com.futo.platformplayer.api.media.models.streams.sources.IHLSManifestSource
import com.futo.platformplayer.api.media.models.streams.sources.IHLSManifestWidevineAudioSource
import com.futo.platformplayer.api.media.models.streams.sources.IHLSManifestWidevineSource
import com.futo.platformplayer.api.media.models.streams.sources.IVideoSource
import com.futo.platformplayer.api.media.models.streams.sources.IVideoUrlSource
import com.futo.platformplayer.api.media.models.streams.sources.IVideoUrlWidevineSource
import com.futo.platformplayer.api.media.models.streams.sources.IWidevineSource
import com.futo.platformplayer.api.media.models.streams.sources.LocalAudioSource
import com.futo.platformplayer.api.media.models.streams.sources.LocalVideoSource
import com.futo.platformplayer.api.media.models.subtitles.ISubtitleSource
import com.futo.platformplayer.api.media.models.video.IPlatformVideoDetails
import com.futo.platformplayer.api.media.models.video.IPlatformVideo
import com.futo.platformplayer.api.media.platforms.js.models.sources.JSAudioUrlRangeSource
import com.futo.platformplayer.api.media.platforms.js.models.sources.JSDashManifestMergingRawSource
import com.futo.platformplayer.api.media.platforms.js.models.sources.JSDashManifestRawAudioSource
import com.futo.platformplayer.api.media.platforms.js.models.sources.JSDashManifestRawSource
import com.futo.platformplayer.api.media.platforms.js.models.sources.JSUMPSource
import com.futo.platformplayer.api.http.ManagedHttpClient
import com.futo.platformplayer.sabr.media3.SabrMediaSource
import com.futo.platformplayer.api.media.platforms.js.models.sources.JSHLSManifestAudioSource
import com.futo.platformplayer.api.media.platforms.js.models.sources.JSSource
import com.futo.platformplayer.api.media.platforms.js.models.sources.JSVideoUrlRangeSource
import com.futo.platformplayer.api.media.platforms.local.models.sources.LocalAudioContentSource
import com.futo.platformplayer.api.media.platforms.local.models.sources.LocalAudioFileSource
import com.futo.platformplayer.api.media.platforms.local.models.sources.LocalVideoContentSource
import com.futo.platformplayer.api.media.platforms.local.models.sources.LocalVideoFileSource
import com.futo.platformplayer.api.media.structures.IPager
import com.futo.platformplayer.awaitCancelConverted
import com.futo.platformplayer.constructs.Event0
import com.futo.platformplayer.constructs.Event1
import com.futo.platformplayer.constructs.TaskHandler
import com.futo.platformplayer.engine.exceptions.ScriptCaptchaRequiredException
import com.futo.platformplayer.engine.exceptions.ScriptReloadRequiredException
import com.futo.platformplayer.fragment.mainactivity.main.ChannelFragment
import com.futo.platformplayer.fragment.mainactivity.main.CreatorSearchResultsFragment
import com.futo.platformplayer.getNowDiffMiliseconds
import com.futo.platformplayer.helpers.VideoHelper
import com.futo.platformplayer.logging.Logger
import com.futo.platformplayer.casting.StateCasting
import com.futo.platformplayer.states.StateApp
import com.futo.platformplayer.states.StatePlatform
import com.futo.platformplayer.video.PlaybackRecovery
import com.futo.platformplayer.video.PlayerManager
import com.futo.platformplayer.views.video.datasources.PluginMediaDrmCallback
import com.futo.platformplayer.views.video.datasources.JSHttpDataSource
import getHttpDataSourceFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

abstract class FutoVideoPlayerBase : RelativeLayout {
    private val TAG = "FutoVideoPlayerBase"

    private var _mediaSource: MediaSource? = null;
    private var _fallbackJob: Job? = null;
    private var _fallbackAttempts = 0;

    var lastVideoSource: IVideoSource? = null
        private set;
    var lastAudioSource: IAudioSource? = null
        private set;

    @OptIn(UnstableApi::class)
    private var _lastVideoMediaSource: MediaSource? = null
        set(value) {
            if (field === value) return;
            (field as? SabrMediaSource)?.let { synchronized(_retiredSources) { _retiredSources.add(it) } };
            field = value;
        }

    @OptIn(UnstableApi::class)
    private val _retiredSources = mutableListOf<SabrMediaSource>();

    @OptIn(UnstableApi::class)
    private fun releaseRetiredSources() {
        val retired = synchronized(_retiredSources) {
            val copy = _retiredSources.toList();
            _retiredSources.clear();
            copy;
        }
        for (source in retired) source.releaseSession();
    }
    private var _lastGeneratedDash: String? = null;
    private var _lastAudioMediaSource: MediaSource? = null;
    private var _lastSubtitleMediaSource: MediaSource? = null;
    private val _referenceObject = Object();
    private val _recovery = PlaybackRecovery(SystemClock::elapsedRealtime) { Settings.instance.playback.getConnectivityLossRestartLimitMs() };
    private val _recoverRunnable = Runnable {
        if (StateApp.instance.hasDefaultNetwork)
            recoverPlayback();
    };
    private val _retryWakeLock by lazy {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager;
        powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Grayjay:PlaybackRetry").apply { setReferenceCounted(false) };
    }
    private val _recoverExpiredRunnable = Runnable {
        val player = exoPlayer?.player ?: return@Runnable;
        val error = player.playerError ?: return@Runnable;
        player.pause();
        onPlaybackError.emit(error);
    };
    private var _liveResumeTime_ms: Long? = null;
    val isWaitingForConnection: Boolean get() = exoPlayer?.isWaitingForConnection ?: false;

    private var _ignoredChapters: ArrayList<IChapter> = arrayListOf();
    private var _chapters: List<IChapter>? = null;

    var exoPlayer: PlayerManager? = null
        private set;
    val exoPlayerStateName: String;

    var playing: Boolean = false;
    val activelyPlaying: Boolean get() = (exoPlayer?.player?.playbackState == Player.STATE_READY) && (exoPlayer?.player?.playWhenReady ?: false)
    val position: Long get() = exoPlayer?.player?.currentPosition ?: 0;
    val duration: Long get() = exoPlayer?.player?.duration ?: 0;

    var isAudioMode: Boolean = false
        private set;

    val onPlayChanged = Event1<Boolean>();
    val onStateChange = Event1<Int>();
    val onPositionDiscontinuity = Event1<Long>();
    val onDatasourceError = Event1<Throwable>();
    val onPlaybackError = Event1<PlaybackException>();

    val onWaitingForConnectionChanged = Event1<Boolean>();

    val onReloadRequired = Event0();

    private var _didCallSourceChange = false;
    private var _lastState: Int = -1;
    private val _swapIdAudio = AtomicInteger(0)
    private val _swapIdVideo = AtomicInteger(0)

    var targetTrackVideoHeight = -1
        private set
    private var _targetTrackAudioBitrate = -1
    @get:OptIn(UnstableApi::class)
    private var _targetTrackAudioOverride: TrackSelectionOverride? = null

    private var _toResume = false;

    private val _playerEventListener = object: Player.Listener {
        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            super.onPlaybackSuppressionReasonChanged(playbackSuppressionReason)
        }

        override fun onSurfaceSizeChanged(width: Int, height: Int) {
            super.onSurfaceSizeChanged(width, height)
            this@FutoVideoPlayerBase.onSurfaceSizeChanged(width, height);
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            super.onIsPlayingChanged(isPlaying);
            this@FutoVideoPlayerBase.onIsPlayingChanged(isPlaying);
            updatePlaying();
        }

        //TODO: Figure out why this is deprecated, and what the alternative is.
        override fun onPlaybackStateChanged(playbackState: Int) {
            super.onPlaybackStateChanged(playbackState)
            this@FutoVideoPlayerBase.onPlaybackStateChanged(playbackState);

            if(_lastState != playbackState) {
                _lastState = playbackState;
                onStateChange.emit(playbackState);
            }
            when(playbackState) {
                Player.STATE_READY -> {
                    if(!_didCallSourceChange) {
                        _didCallSourceChange = true;
                        onSourceChanged(lastVideoSource, lastAudioSource, _toResume);
                    }
                }
            }

            updatePlaying();
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            super.onPlayWhenReadyChanged(playWhenReady, reason)
            if (!playWhenReady)
                cancelRecovery();
            updatePlaying();
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            super.onTimelineChanged(timeline, reason);
            val resumeTime_ms = _liveResumeTime_ms ?: return;
            val window = getLiveWindow() ?: return;
            _liveResumeTime_ms = null;
            getStartTime(window)?.let { seekToAvailable(window, resumeTime_ms - it) };
        }

        fun updatePlaying() {
            val newPlaying = exoPlayer?.let { it.player.playWhenReady && it.player.playbackState != Player.STATE_ENDED && (it.player.playbackState != Player.STATE_IDLE || it.isWaitingForConnection) } ?: false
            if (newPlaying == playing) {
                return;
            }

            playing = newPlaying;
            onPlayChanged.emit(playing);
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            super.onVideoSizeChanged(videoSize)
            this@FutoVideoPlayerBase.onVideoSizeChanged(videoSize);
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            super.onPositionDiscontinuity(oldPosition, newPosition, reason);
            onPositionDiscontinuity.emit(newPosition.positionMs);
        }

        override fun onCues(cueGroup: CueGroup) {
            super.onCues(cueGroup)
            Logger.i(TAG, "CUE GROUP: ${cueGroup.cues.firstOrNull()?.text}");
        }

        override fun onPlayerError(error: PlaybackException) {
            super.onPlayerError(error);
            this@FutoVideoPlayerBase.onPlayerError(error);
        }
    };

    constructor(stateName: String, context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0, defStyleRes: Int = 0) : super(context, attrs, defStyleAttr, defStyleRes) {
        this.exoPlayerStateName = stateName;
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow();

        Logger.v(TAG, "Attached onConnectionAvailable listener.");
        StateApp.instance.onConnectionAvailable.subscribe(_referenceObject) {
            val shouldRestartPlayback = _recovery.onConnectionAvailable();
            Logger.i(TAG, "onConnectionAvailable shouldRestartPlayback = $shouldRestartPlayback, position = $position, duration = $duration");
            if (shouldRestartPlayback)
                recoverPlayback();
        };
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow();

        Logger.i(TAG, "Detached onConnectionAvailable listener.");
        StateApp.instance.onConnectionAvailable.remove(_referenceObject);
        cancelRecovery();
    }

    open fun switchToVideoMode() {
        Logger.i(TAG, "Switching to Video Mode");
        isAudioMode = false;
        val player = exoPlayer ?: return
        player.player.trackSelectionParameters =
            player.player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, isAudioMode)
                .build()
    }
    open fun switchToAudioMode(video: IPlatformVideoDetails?) {
        Logger.i(TAG, "Switching to Audio Mode");
        isAudioMode = true;
        val player = exoPlayer ?: return
        player.player.trackSelectionParameters =
            player.player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, isAudioMode)
                .build()
    }

    fun seekTo(ms: Long) {
        Logger.i(TAG, "Seeking to [${ms}ms]");
        exoPlayer?.player?.seekTo(ms);
    }
    fun seekToEnd(ms: Long = 0) {
        val duration = Math.max(exoPlayer?.player?.duration ?: 0, 0);
        exoPlayer?.player?.seekTo(Math.max(duration - ms, 0));
    }
    fun seekFromCurrent(ms: Long) {
        val to = Math.max((exoPlayer?.player?.currentPosition ?: 0) + ms, 0);
        exoPlayer?.player?.seekTo(Math.min(to, exoPlayer?.player?.duration ?: to));
    }

    fun changePlayer(newPlayer: PlayerManager?) {
        if (exoPlayer !== newPlayer) _fallbackJob?.cancel();
        exoPlayer?.modifyState(exoPlayerStateName, {state -> if (state.listener === _playerEventListener) state.listener = null});
        newPlayer?.modifyState(exoPlayerStateName, {state -> state.listener = _playerEventListener});
        exoPlayer = newPlayer;
    }

    //TODO: Temporary solution, Implement custom track selector without using constraints
    fun selectVideoTrack(height: Int) {
        targetTrackVideoHeight = height;
        updateTrackSelector();
    }
    fun selectAudioTrack(bitrate: Int) {
        _targetTrackAudioOverride = null;
        _targetTrackAudioBitrate = bitrate;
        updateTrackSelector();
    }
    @OptIn(UnstableApi::class)
    fun selectAudioTrack(group: TrackGroup, index: Int) {
        _targetTrackAudioBitrate = -1;
        _targetTrackAudioOverride = TrackSelectionOverride(group, listOf(index));
        updateTrackSelector();
    }
    @OptIn(UnstableApi::class)
    fun clearAudioTrackSelection() {
        _targetTrackAudioOverride = null;
        _targetTrackAudioBitrate = -1;
        updateTrackSelector();
    }
    @OptIn(UnstableApi::class)
    private fun updateTrackSelector() {
        var builder = DefaultTrackSelector.Parameters.Builder(context);
        if(targetTrackVideoHeight > 0) {
            builder = builder
                .setMinVideoSize(0, targetTrackVideoHeight - 10)
                .setMaxVideoSize(9999, targetTrackVideoHeight + 10);
        }

        val audioOverride = _targetTrackAudioOverride;
        if(audioOverride != null) {
            builder = builder.addOverride(audioOverride);
        }
        else if(_targetTrackAudioBitrate > 0) {
            builder = builder.setMaxAudioBitrate(_targetTrackAudioBitrate);
        }

        builder = if (isAudioMode) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
        } else {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
        }

        val trackSelector = exoPlayer?.player?.trackSelector;
        if(trackSelector != null) {
            trackSelector.parameters = builder.build();
        }
    }

    fun setChapters(chapters: List<IChapter>?) {
        _ignoredChapters = arrayListOf();
        _chapters = chapters;
    }
    fun getChapters(): List<IChapter> {
        return _chapters?.let { it.toList() } ?: listOf();
    }
    fun ignoreChapter(chapter: IChapter) {
        synchronized(_ignoredChapters) {
            if(!_ignoredChapters.contains(chapter))
                _ignoredChapters.add(chapter);
        }
    }
    fun getCurrentChapter(pos: Long): IChapter? {
        val toIgnore = synchronized(_ignoredChapters){ _ignoredChapters.toList() };
        return _chapters?.let { chaps -> chaps.find { pos.toDouble() / 1000 > it.timeStart && pos.toDouble() / 1000 < it.timeEnd && (toIgnore.isEmpty() || !toIgnore.contains(it)) } };
    }

    suspend fun setSource(videoSource: IVideoSource?, audioSource: IAudioSource? = null, play: Boolean = false, keepSubtitles: Boolean = false, resume: Boolean = false) {
        swapSources(videoSource, audioSource,resume, play, keepSubtitles);
    }
    suspend fun swapSources(videoSource: IVideoSource?, audioSource: IAudioSource?, resume: Boolean = true, play: Boolean = true, keepSubtitles: Boolean = false): Boolean {
        _fallbackJob?.cancel();
        _fallbackAttempts = 0;
        return swapSourcesInternal(videoSource, audioSource, resume, play, keepSubtitles);
    }
    private suspend fun swapSourcesInternal(videoSource: IVideoSource?, audioSource: IAudioSource?, resume: Boolean, play: Boolean, keepSubtitles: Boolean): Boolean {
        val didSet = withContext(Dispatchers.IO) {
            var videoSourceUsed = videoSource;
            var audioSourceUsed = audioSource;
            if(videoSource is JSDashManifestRawSource && audioSource is JSDashManifestRawAudioSource){
                videoSource.getUnderlyingPlugin()?.busy {
                    videoSourceUsed = JSDashManifestMergingRawSource(videoSource, audioSource);
                    audioSourceUsed = null;
                }
            }

            val didSetVideo = swapSourceInternal(videoSourceUsed, play, resume);
            val didSetAudio = swapSourceInternal(audioSourceUsed, play, resume);
            if(!keepSubtitles)
                _lastSubtitleMediaSource = null;

            return@withContext didSetVideo && didSetAudio
        }

        return withContext(Dispatchers.Main) {
            if (didSet)
                return@withContext loadSelectedSources(play, resume)
            releaseRetiredSources()
            return@withContext true
        }
    }
    suspend fun swapSource(videoSource: IVideoSource?, resume: Boolean = true, play: Boolean = true): Boolean {
        _fallbackJob?.cancel();
        _fallbackAttempts = 0;
        val didSet = withContext(Dispatchers.IO) {
            var videoSourceUsed = videoSource;
            if (videoSource is JSDashManifestRawSource && lastVideoSource is JSDashManifestMergingRawSource)
                videoSourceUsed = JSDashManifestMergingRawSource(videoSource, (lastVideoSource as JSDashManifestMergingRawSource).audio);
            return@withContext swapSourceInternal(videoSourceUsed, play, resume);
        }
        return withContext(Dispatchers.Main) {
            if (didSet)
                return@withContext loadSelectedSources(play, resume);
            releaseRetiredSources();
            return@withContext true;
        }
    }
    suspend fun swapSource(audioSource: IAudioSource?, resume: Boolean = true, play: Boolean = true): Boolean {
        _fallbackJob?.cancel();
        _fallbackAttempts = 0;
        withContext(Dispatchers.IO) {
            if (audioSource is JSDashManifestRawAudioSource && lastVideoSource is JSDashManifestMergingRawSource)
                swapSourceInternal(JSDashManifestMergingRawSource((lastVideoSource as JSDashManifestMergingRawSource).video, audioSource), play, resume);
            else
                swapSourceInternal(audioSource, play, resume);
        }
        return withContext(Dispatchers.Main) {
            return@withContext loadSelectedSources(play, resume);
        }
    }

    @OptIn(UnstableApi::class)
    suspend fun swapSubtitles(subtitles: ISubtitleSource?) {
        if(subtitles == null)
            clearSubtitles();
        else {
            if(SUPPORTED_SUBTITLES.contains(subtitles.format?.lowercase())) {
                if (!subtitles.hasFetch) {
                    _lastSubtitleMediaSource = SingleSampleMediaSource.Factory(DefaultDataSource.Factory(context, DefaultHttpDataSource.Factory().setUserAgent(DEFAULT_USER_AGENT)))
                        .createMediaSource(MediaItem.SubtitleConfiguration.Builder(Uri.parse(subtitles.url))
                            .setMimeType(subtitles.format)
                            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                            .build(),
                            C.TIME_UNSET);
                    loadSelectedSources(true, true);
                } else {
                    withContext(Dispatchers.IO) {
                        try {
                            val subUri = subtitles.getSubtitlesURI() ?: return@withContext;
                            withContext(Dispatchers.Main) {
                                try {
                                    _lastSubtitleMediaSource = SingleSampleMediaSource.Factory(DefaultDataSource.Factory(context, DefaultHttpDataSource.Factory().setUserAgent(DEFAULT_USER_AGENT)))
                                        .createMediaSource(MediaItem.SubtitleConfiguration.Builder(subUri)
                                            .setMimeType(subtitles.format)
                                            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                                            .build(),
                                            C.TIME_UNSET);
                                    loadSelectedSources(true, true);
                                } catch (e: Throwable) {
                                    Logger.e(TAG, "Failed to load selected sources after subtitle download.", e)
                                }
                            }
                        } catch (e: Throwable) {
                            Logger.e(TAG, "Failed to get subtitles URI.", e)
                        }
                    }
                }
            }
            else
                clearSubtitles();
        }
    }
    private fun clearSubtitles() {
        _lastSubtitleMediaSource = null;
        loadSelectedSources(true, true);
    }


    private fun swapSourceInternal(videoSource: IVideoSource?, play: Boolean, resume: Boolean): Boolean {
        setLoading(false)
        val swapId = _swapIdVideo.incrementAndGet()
        _lastGeneratedDash = null;
        val didSet = when(videoSource) {
            is LocalVideoSource -> { swapVideoSourceLocal(videoSource); true; }
            is JSVideoUrlRangeSource -> { swapVideoSourceUrlRange(videoSource); true; }
            is IDashManifestWidevineSource -> { swapVideoSourceDashWidevine(videoSource); true }
            is IDashManifestSource -> { swapVideoSourceDash(videoSource); true;}
            is JSDashManifestRawSource -> swapVideoSourceDashRaw(videoSource, play, resume, swapId);
            is JSUMPSource -> { swapVideoSourceUMP(videoSource); true; }
            is IHLSManifestWidevineSource -> { swapVideoSourceHLSWidevine(videoSource); true; }
            is IHLSManifestSource -> { swapVideoSourceHLS(videoSource); true; }
            is IVideoUrlWidevineSource -> { swapVideoSourceUrlWidevine(videoSource); true; }
            is IVideoUrlSource -> { swapVideoSourceUrl(videoSource); true; }
            is LocalVideoFileSource -> { swapVideoSourceLocalFile(videoSource); true; }
            is LocalVideoContentSource -> { swapVideoSourceLocalContent(videoSource); true; }
            null -> { _lastVideoMediaSource = null; true;}
            else -> throw IllegalArgumentException("Unsupported video source [${videoSource.javaClass.simpleName}]");
        }
        lastVideoSource = videoSource;
        return didSet;
    }
    private fun swapSourceInternal(audioSource: IAudioSource?, play: Boolean, resume: Boolean): Boolean {
        setLoading(false)
        val swapId = _swapIdAudio.incrementAndGet()
        val didSet = when(audioSource) {
            is LocalAudioSource -> {swapAudioSourceLocal(audioSource); true; }
            is JSAudioUrlRangeSource -> { swapAudioSourceUrlRange(audioSource); true; }
            is IHLSManifestWidevineAudioSource -> { swapAudioSourceHLSWidevine(audioSource); true; }
            is JSHLSManifestAudioSource -> { swapAudioSourceHLS(audioSource); true; }
            is JSDashManifestRawAudioSource -> swapAudioSourceDashRaw(audioSource, play, resume, swapId);
            is IAudioUrlWidevineSource -> { swapAudioSourceUrlWidevine(audioSource); true; }
            is IAudioUrlSource -> { swapAudioSourceUrl(audioSource); true; }
            is LocalAudioFileSource -> { swapAudioSourceLocalFile(audioSource); true; }
            is LocalAudioContentSource -> { swapAudioSourceLocalContent(audioSource); true; }
            null -> { _lastAudioMediaSource = null; true; }
            else -> throw IllegalArgumentException("Unsupported video source [${audioSource.javaClass.simpleName}]");
        }
        lastAudioSource = audioSource;
        return didSet;
    }

    //Video loads
    @OptIn(UnstableApi::class)
    private fun swapVideoSourceLocal(videoSource: LocalVideoSource) {
        Logger.i(TAG, "Loading VideoSource [Local]");
        val file = File(videoSource.absoluteFilePath);
        if(!file.exists())
            throw IllegalArgumentException("File not found at ${file.parent}. If it is on an SD card, put the card in, or open Downloads to find the folder.");
        _lastVideoMediaSource = ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context))
            .createMediaSource(MediaItem.fromUri(Uri.fromFile(file)));
    }
    @OptIn(UnstableApi::class)
    private fun swapVideoSourceLocalFile(videoSource: LocalVideoFileSource) {
        Logger.i(TAG, "Loading VideoSource [Local]");
        val file = videoSource.file;
        if(!file.exists())
            throw IllegalArgumentException("File for this video does not exist");
        _lastVideoMediaSource = ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context))
            .createMediaSource(MediaItem.fromUri(Uri.fromFile(file)));
    }
    @OptIn(UnstableApi::class)
    private fun swapVideoSourceLocalContent(videoSource: LocalVideoContentSource) {
        Logger.i(TAG, "Loading VideoSource [Local]");
        if(!videoSource.contentUrl.startsWith("content://"))
            throw IllegalArgumentException("Not a content uri");
        _lastVideoMediaSource = ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context))
            .createMediaSource(MediaItem.fromUri(videoSource.contentUrl));
    }
    @OptIn(UnstableApi::class)
    private fun swapVideoSourceUrlRange(videoSource: JSVideoUrlRangeSource) {
        Logger.i(TAG, "Loading JSVideoUrlRangeSource");
        if(videoSource.hasItag) {
            //Temporary workaround for Youtube
            try {
                val results = VideoHelper.convertItagSourceToChunkedDashSource(videoSource);
                _lastGeneratedDash = results.second;
                _lastVideoMediaSource = results.first;
                return;
            }
            //If it fails to create the dash workaround, fallback to standard progressive
            catch(ex: Exception) {
                Logger.i(TAG, "Dash manifest workaround failed for video, falling back to progressive due to ${ex.message}");
                _lastVideoMediaSource = ProgressiveMediaSource.Factory(videoSource.getHttpDataSourceFactory())
                    .createMediaSource(MediaItem.fromUri(videoSource.getVideoUrl()));
                return;
            }
        }
        else throw IllegalArgumentException("source without itag data...");
    }
    @OptIn(UnstableApi::class)
    private fun swapVideoSourceUrl(videoSource: IVideoUrlSource) {
        Logger.i(TAG, "Loading VideoSource [Url]");
        val dataSource = if(videoSource is JSSource && videoSource.requiresCustomDatasource)
            videoSource.getHttpDataSourceFactory()
        else
            DefaultHttpDataSource.Factory().setUserAgent(DEFAULT_USER_AGENT);
        _lastVideoMediaSource = ProgressiveMediaSource.Factory(dataSource)
            .createMediaSource(MediaItem.fromUri(videoSource.getVideoUrl()));
    }
    @OptIn(UnstableApi::class)
    private fun createDrmCallback(source: IWidevineSource, dataSource: HttpDataSource.Factory): MediaDrmCallback {
        val baseCallback = HttpMediaDrmCallback(source.licenseUri, dataSource)
        if (!source.hasLicenseRequestExecutor)
            return baseCallback

        val executor = source.getLicenseRequestExecutor()
        if (executor == null) {
            Logger.w(TAG, "License request executor unavailable, falling back to direct license requests")
            return baseCallback
        }

        return PluginMediaDrmCallback(baseCallback, executor, source.licenseUri)
    }

    @OptIn(UnstableApi::class)
    private fun createDrmSessionManager(source: IWidevineSource, callback: MediaDrmCallback): DefaultDrmSessionManager {
        val builder = DefaultDrmSessionManager.Builder().setMultiSession(true)
        val certificate = source.serviceCertificate
        if (certificate != null) {
            builder.setUuidAndExoMediaDrmProvider(C.WIDEVINE_UUID) { uuid ->
                FrameworkMediaDrm.newInstance(uuid).apply {
                    // Privacy mode: the CDM encrypts its client id with the provider certificate.
                    // Both the privacyMode flag and the certificate are required; the flag alone
                    // keeps plaintext client ids, the certificate alone is ignored on some CDMs.
                    try {
                        setPropertyString("privacyMode", "enable")
                        setPropertyByteArray("serviceCertificate", certificate)
                    } catch (e: Throwable) {
                        Logger.w(TAG, "Failed to set Widevine service certificate, continuing without it", e)
                    }
                }
            }
        }
        return builder.build(callback)
    }

    @OptIn(UnstableApi::class)
    private fun swapVideoSourceUrlWidevine(videoSource: IVideoUrlWidevineSource) {
        Logger.i(TAG, "Loading VideoSource [UrlWidevine]");
        val dataSource = if(videoSource is JSSource && videoSource.requiresCustomDatasource)
            videoSource.getHttpDataSourceFactory()
        else
            DefaultHttpDataSource.Factory().setUserAgent(DEFAULT_USER_AGENT)

        val callback = createDrmCallback(videoSource, dataSource)

        _lastVideoMediaSource = ProgressiveMediaSource.Factory(dataSource)
            .setDrmSessionManagerProvider {
                createDrmSessionManager(videoSource, callback)
            }
            .createMediaSource(
                MediaItem.fromUri(videoSource.getVideoUrl())
            )
    }
    @OptIn(UnstableApi::class)
    private fun swapVideoSourceDash(videoSource: IDashManifestSource) {
        Logger.i(TAG, "Loading VideoSource [Dash]");
        val dataSource = if(videoSource is JSSource && (videoSource.requiresCustomDatasource))
            videoSource.getHttpDataSourceFactory()
        else
            DefaultHttpDataSource.Factory().setUserAgent(DEFAULT_USER_AGENT);
        _lastVideoMediaSource = DashMediaSource.Factory(dataSource)
            .createMediaSource(MediaItem.fromUri(videoSource.url))
    }
    @OptIn(UnstableApi::class)
    private fun swapVideoSourceDashWidevine(videoSource: IDashManifestWidevineSource) {
        Logger.i(TAG, "Loading VideoSource [DashWidevine]")
        val dataSource =
            if (videoSource is JSSource && (videoSource.requiresCustomDatasource)) videoSource.getHttpDataSourceFactory()
            else DefaultHttpDataSource.Factory().setUserAgent(DEFAULT_USER_AGENT)

        val callback = createDrmCallback(videoSource, dataSource)

        _lastVideoMediaSource = DashMediaSource.Factory(dataSource).setDrmSessionManagerProvider {
                createDrmSessionManager(videoSource, callback)
            }.createMediaSource(MediaItem.fromUri(videoSource.url))
    }
    @OptIn(UnstableApi::class)
    private fun swapVideoSourceDashRaw(videoSource: JSDashManifestRawSource, play: Boolean, resume: Boolean, swapId: Int): Boolean {
        Logger.i(TAG, "Loading VideoSource [Dash]");

        if(videoSource.hasGenerate) {
            findViewTreeLifecycleOwner()?.lifecycle?.coroutineScope?.launch(Dispatchers.IO) {
                val scope = this;
                var startId = -1;
                try {
                    val plugin = videoSource.getUnderlyingPlugin() ?: return@launch;
                    startId = plugin.getUnderlyingPlugin()?.runtimeId ?: -1;
                    val generatedDef = plugin.busy { videoSource.generateAsync(scope); };
                    withContext(Dispatchers.Main) {
                        if (generatedDef.estDuration >= 0) {
                            setLoading(generatedDef.estDuration)
                        } else {
                            setLoading(true)
                        }
                    }
                    val generated = generatedDef.awaitCancelConverted();
                    if (_swapIdVideo.get() != swapId) {
                        return@launch
                    }

                    withContext(Dispatchers.Main) {
                        setLoading(false)
                    }
                    if (generated != null) {
                        withContext(Dispatchers.Main) {
                            val dataSource = if(videoSource is JSSource && (videoSource.requiresCustomDatasource))
                                withContext(Dispatchers.IO) { videoSource.getHttpDataSourceFactory() }
                            else
                                DefaultHttpDataSource.Factory().setUserAgent(DEFAULT_USER_AGENT);

                            if(dataSource is JSHttpDataSource.Factory && videoSource is JSDashManifestMergingRawSource)
                                dataSource.setRequestExecutor2(withContext(Dispatchers.IO){videoSource.audio.getRequestExecutor()});
                            _lastVideoMediaSource = DashMediaSource.Factory(dataSource)
                                .createMediaSource(
                                    DashManifestParser().parse(
                                        Uri.parse(videoSource.url),
                                        ByteArrayInputStream(
                                            generated?.toByteArray() ?: ByteArray(0)
                                        )
                                    )
                                );
                            if(lastVideoSource == videoSource || (videoSource is JSDashManifestMergingRawSource && videoSource.video == lastVideoSource));
                                loadSelectedSources(play, resume);
                        }
                    }
                }
                catch(reloadRequired: ScriptReloadRequiredException) {
                    Logger.i(TAG, "Reload required detected");
                    val plugin = videoSource.getUnderlyingPlugin();
                    if(plugin == null)
                        return@launch;
                    if(startId != -1 && plugin.getUnderlyingPlugin()?.runtimeId != startId)
                        return@launch;
                    StatePlatform.instance.handleReloadRequired(reloadRequired, {
                        onReloadRequired.emit();
                    });
                }
                catch(ex: Throwable) {
                    Logger.e(TAG, "DashRaw generator failed", ex);
                } finally {
                    withContext(Dispatchers.Main) {
                        setLoading(false)
                    }
                }
            }
            return false;
        }
        else {
            val dataSource = if(videoSource is JSSource && (videoSource.requiresCustomDatasource))
                videoSource.getHttpDataSourceFactory()
            else
                DefaultHttpDataSource.Factory().setUserAgent(DEFAULT_USER_AGENT);

            if(dataSource is JSHttpDataSource.Factory && videoSource is JSDashManifestMergingRawSource)
                dataSource.setRequestExecutor2(videoSource.audio.getRequestExecutor());
            _lastVideoMediaSource = DashMediaSource.Factory(dataSource)
                .createMediaSource(DashManifestParser().parse(Uri.parse(videoSource.url),
                    ByteArrayInputStream(videoSource.manifest?.toByteArray() ?: ByteArray(0))));
            return true;
        }
    }
    @OptIn(UnstableApi::class)
    private fun swapVideoSourceHLS(videoSource: IHLSManifestSource) {
        Logger.i(TAG, "Loading VideoSource [HLS]");
        val dataSource = if(videoSource is JSSource && videoSource.requiresCustomDatasource)
            videoSource.getHttpDataSourceFactory()
        else
            DefaultHttpDataSource.Factory().setUserAgent(DEFAULT_USER_AGENT);
        _lastVideoMediaSource = HlsMediaSource.Factory(dataSource)
            .createMediaSource(MediaItem.fromUri(videoSource.url));
    }

    @OptIn(UnstableApi::class)
    private fun swapVideoSourceHLSWidevine(videoSource: IHLSManifestWidevineSource) {
        Logger.i(TAG, "Loading VideoSource [HLSWidevine]");
        val dataSource = if(videoSource is JSSource && videoSource.requiresCustomDatasource)
            videoSource.getHttpDataSourceFactory()
        else
            DefaultHttpDataSource.Factory().setUserAgent(DEFAULT_USER_AGENT);

        val callback = createDrmCallback(videoSource, dataSource)

        _lastVideoMediaSource = HlsMediaSource.Factory(dataSource)
            .setDrmSessionManagerProvider {
                createDrmSessionManager(videoSource, callback)
            }
            .createMediaSource(MediaItem.fromUri(videoSource.url));
    }

    @OptIn(UnstableApi::class)
    private fun swapVideoSourceUMP(videoSource: JSUMPSource) {
        Logger.i(TAG, "Loading VideoSource [UMP]");
        val playbackSettings = Settings.instance.playback;
        val quality = if (StateApp.instance.isCurrentMetered()) playbackSettings.preferredMeteredQuality
            else playbackSettings.preferredQuality;
        val targetPixels = playbackSettings.getCurrentPreferredQualityPixelCount();
        targetTrackVideoHeight = if (quality > 0)
            videoSource.videoFormats.minByOrNull { kotlin.math.abs(it.width.toLong() * it.height - targetPixels) }?.height ?: -1
        else -1;

        val spec = videoSource.toStreamSpec({ ManagedHttpClient().apply {
            user_agent = DEFAULT_USER_AGENT;
            setCallTimeout(SABR_CALL_TIMEOUT_MS);
            setReadTimeout(SABR_READ_TIMEOUT_MS);
        } }, ownsClient = true);
        val mediaItem = MediaItem.fromUri("sabr://${videoSource.videoId}");

        val display = context.resources.displayMetrics;

        val bandwidthBytesPerSec = androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
            .getSingletonInstance(context).bitrateEstimate / 8;

        _lastVideoMediaSource = SabrMediaSource.Factory(spec)
            .setInitialStateProvider { StateCasting.instance.takeHandBackState(videoSource.videoId) }
            .setBackoffListener { delayMs: Long? -> post { onSabrBackoff(delayMs) } }
            .setViewport(maxOf(display.widthPixels, display.heightPixels),
                minOf(display.widthPixels, display.heightPixels))
            .setInitialBandwidth(bandwidthBytesPerSec)
            .createMediaSource(mediaItem);
        _lastAudioMediaSource = null;
    }

    @OptIn(UnstableApi::class)
    fun exportSabrState(): com.futo.platformplayer.sabr.SabrSession.Transferable? =
        (_lastVideoMediaSource as? SabrMediaSource)?.exportTransferable();

    @OptIn(UnstableApi::class)
    fun stopAndReleaseSabrSession() {
        stop();
        (_lastVideoMediaSource as? SabrMediaSource)?.releaseSession();
    }

    private fun onSabrBackoff(delayMs: Long?) {
        if (lastVideoSource !is JSUMPSource) return;
        if (delayMs != null && delayMs >= SABR_BACKOFF_UI_THRESHOLD_MS)
            setLoading(delayMs.toInt());
        else if (delayMs == null)
            setLoading(false);
    }


    //Audio loads
    @OptIn(UnstableApi::class)
    private fun swapAudioSourceLocal(audioSource: LocalAudioSource) {
        Logger.i(TAG, "Loading AudioSource [Local]");
        val file = File(audioSource.absoluteFilePath);
        if(!file.exists())
            throw IllegalArgumentException("File not found at ${file.parent}. If it is on an SD card, put the card in, or open Downloads to find the folder.");
        _lastAudioMediaSource = ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context))
            .createMediaSource(MediaItem.fromUri(Uri.fromFile(file)));
    }
    @OptIn(UnstableApi::class)
    private fun swapAudioSourceLocalFile(audioSource: LocalAudioFileSource) {
        Logger.i(TAG, "Loading VideoSource [Local]");
        val file = audioSource.file;
        if(!file.exists())
            throw IllegalArgumentException("File for this video does not exist");
        _lastAudioMediaSource = ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context))
            .createMediaSource(MediaItem.fromUri(Uri.fromFile(file)));
    }
    @OptIn(UnstableApi::class)
    private fun swapAudioSourceLocalContent(audioSource: LocalAudioContentSource) {
        Logger.i(TAG, "Loading VideoSource [Local]");
        if(!audioSource.contentUrl.startsWith("content://"))
            throw IllegalArgumentException("Not a content uri");
        _lastAudioMediaSource = ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context))
            .createMediaSource(MediaItem.fromUri(audioSource.contentUrl));
    }
    @OptIn(UnstableApi::class)
    private fun swapAudioSourceUrlRange(audioSource: JSAudioUrlRangeSource) {
        Logger.i(TAG, "Loading JSAudioUrlRangeSource");
        if(audioSource.hasItag) {
            try {
                _lastAudioMediaSource = VideoHelper.convertItagSourceToChunkedDashSource(audioSource);
                if(_lastAudioMediaSource == null)
                    throw java.lang.IllegalStateException("Missing required parameters for dash workaround?");
                return;
            }
            //If it fails to create the dash workaround, fallback to standard progressive
            catch(ex: Exception) {
                Logger.i(TAG, "Dash manifest workaround failed for audio, falling back to progressive due to ${ex.message}");
                _lastAudioMediaSource = ProgressiveMediaSource.Factory(audioSource.getHttpDataSourceFactory())
                    .createMediaSource(MediaItem.fromUri((audioSource as IAudioUrlSource).getAudioUrl()));
                return;
            }
        }
        else throw IllegalArgumentException("source without itag data...")
    }
    @OptIn(UnstableApi::class)
    private fun swapAudioSourceUrl(audioSource: IAudioUrlSource) {
        Logger.i(TAG, "Loading AudioSource [Url]");
        val dataSource = if(audioSource is JSSource && audioSource.requiresCustomDatasource)
            audioSource.getHttpDataSourceFactory()
        else
            DefaultHttpDataSource.Factory().setUserAgent(DEFAULT_USER_AGENT);
        _lastAudioMediaSource = ProgressiveMediaSource.Factory(dataSource)
            .createMediaSource(MediaItem.fromUri(audioSource.getAudioUrl()));
    }
    @OptIn(UnstableApi::class)
    private fun swapAudioSourceHLS(audioSource: IHLSManifestAudioSource) {
        Logger.i(TAG, "Loading AudioSource [HLS]");
        val dataSource = if(audioSource is JSSource && audioSource.requiresCustomDatasource)
            audioSource.getHttpDataSourceFactory()
        else
            DefaultHttpDataSource.Factory().setUserAgent(DEFAULT_USER_AGENT);
        _lastAudioMediaSource = HlsMediaSource.Factory(dataSource)
            .createMediaSource(MediaItem.fromUri(audioSource.url));
    }

    @OptIn(UnstableApi::class)
    private fun swapAudioSourceHLSWidevine(audioSource: IHLSManifestWidevineAudioSource) {
        Logger.i(TAG, "Loading AudioSource [HLSWidevine]");
        val dataSource = if(audioSource is JSSource && audioSource.requiresCustomDatasource)
            audioSource.getHttpDataSourceFactory()
        else
            DefaultHttpDataSource.Factory().setUserAgent(DEFAULT_USER_AGENT);

        val callback = createDrmCallback(audioSource, dataSource)

        _lastAudioMediaSource = HlsMediaSource.Factory(dataSource)
            .setDrmSessionManagerProvider {
                createDrmSessionManager(audioSource, callback)
            }
            .createMediaSource(MediaItem.fromUri(audioSource.url));
    }

    @OptIn(UnstableApi::class)
    private fun swapAudioSourceDashRaw(audioSource: JSDashManifestRawAudioSource, play: Boolean, resume: Boolean, swapId: Int): Boolean {
        Logger.i(TAG, "Loading AudioSource [DashRaw]");
        if(audioSource.hasGenerate) {
            findViewTreeLifecycleOwner()?.lifecycle?.coroutineScope?.launch(Dispatchers.IO) {
                val scope = this;
                var startId = -1;
                try {
                    val plugin = audioSource.getUnderlyingPlugin() ?: return@launch;
                    startId = audioSource.getUnderlyingPlugin()?.getUnderlyingPlugin()?.runtimeId ?: -1;
                    val generatedDef = plugin.busy { audioSource.generateAsync(scope); }
                    withContext(Dispatchers.Main) {
                        if (generatedDef.estDuration >= 0) {
                            setLoading(generatedDef.estDuration)
                        } else {
                            setLoading(true)
                        }
                    }
                    val generated = generatedDef.awaitCancelConverted();
                    if (_swapIdAudio.get() != swapId) {
                        return@launch
                    }
                    withContext(Dispatchers.Main) {
                        setLoading(false)
                    }
                    if(generated != null) {
                        val dataSource = if(audioSource is JSSource && (audioSource.requiresCustomDatasource))
                            audioSource.getHttpDataSourceFactory()
                        else
                            DefaultHttpDataSource.Factory().setUserAgent(DEFAULT_USER_AGENT);
                        withContext(Dispatchers.Main) {
                            _lastVideoMediaSource = DashMediaSource.Factory(dataSource)
                                .createMediaSource(DashManifestParser().parse(Uri.parse(audioSource.url),
                                    ByteArrayInputStream(generated?.toByteArray() ?: ByteArray(0))));
                            loadSelectedSources(play, resume);
                        }
                    }
                }
                catch(reloadRequired: ScriptReloadRequiredException) {
                    Logger.i(TAG, "Reload required detected");
                    val plugin = audioSource.getUnderlyingPlugin();
                    if(plugin == null)
                        return@launch;
                    if(startId != -1 && plugin.getUnderlyingPlugin()?.runtimeId != startId)
                        return@launch;
                    StatePlatform.instance.reEnableClient(plugin.id, {
                        onReloadRequired.emit();
                    });
                }
                catch(ex: Throwable) {

                } finally {
                    withContext(Dispatchers.Main) {
                        setLoading(false)
                    }
                }
            }
            return false;
        }
        else {
            val dataSource = if(audioSource is JSSource && (audioSource.requiresCustomDatasource))
                audioSource.getHttpDataSourceFactory()
            else
                DefaultHttpDataSource.Factory().setUserAgent(DEFAULT_USER_AGENT);
            _lastVideoMediaSource = DashMediaSource.Factory(dataSource)
                .createMediaSource(
                    DashManifestParser().parse(
                        Uri.parse(audioSource.url),
                        ByteArrayInputStream(audioSource.manifest?.toByteArray() ?: ByteArray(0))
                    )
                );
            return true;
        }
    }

    @OptIn(UnstableApi::class)
    private fun swapAudioSourceUrlWidevine(audioSource: IAudioUrlWidevineSource) {
        Logger.i(TAG, "Loading AudioSource [UrlWidevine]")
        val dataSource = if (audioSource is JSSource && audioSource.requiresCustomDatasource)
            audioSource.getHttpDataSourceFactory()
        else
            DefaultHttpDataSource.Factory().setUserAgent(DEFAULT_USER_AGENT)

        val callback = createDrmCallback(audioSource, dataSource)

        _lastAudioMediaSource = ProgressiveMediaSource.Factory(dataSource)
            .setDrmSessionManagerProvider {
                createDrmSessionManager(audioSource, callback)
            }
            .createMediaSource(
                MediaItem.fromUri(audioSource.getAudioUrl())
            )
    }


    //Prefered source selection
    fun getPreferredVideoSource(video: IPlatformVideoDetails, targetPixels: Int = -1): IVideoSource? {
        val usePreview = false;
        if(usePreview) {
            if(video.preview != null && video.preview is VideoMuxedSourceDescriptor)
                return (video.preview as VideoMuxedSourceDescriptor).videoSources.last();
            return null;
        }
        else if(video.live != null)
            return video.live;
        else if(video.dash != null)
            return video.dash;
        else if(video.hls != null)
            return video.hls;
        else
            return VideoHelper.selectBestVideoSource(video.video, targetPixels, PREFERED_VIDEO_CONTAINERS)
    }
    fun getPreferredAudioSource(video: IPlatformVideoDetails, preferredLanguage: String?): IAudioSource? {
        return VideoHelper.selectBestAudioSource(video.video, PREFERED_AUDIO_CONTAINERS, preferredLanguage);
    }

    fun getPreferredSubtitleSource(video: IPlatformVideoDetails, preferredLanguage: String?): ISubtitleSource? {
        return VideoHelper.selectBestSubtitleSource(video.subtitles, preferredLanguage);
    }

    @OptIn(UnstableApi::class)
    private fun loadSelectedSources(play: Boolean, resume: Boolean): Boolean {
        val sourceVideo = _lastVideoMediaSource;
        val sourceAudio = _lastAudioMediaSource;
        val sourceSubs = _lastSubtitleMediaSource;

        updateTrackSelector()

        beforeSourceChanged();

        val source = mergeMediaSources(sourceVideo, sourceAudio, sourceSubs);
        if(source == null) {
            releaseRetiredSources();
            return false;
        }
        _mediaSource = source;

        reloadMediaSource(play, resume);
        releaseRetiredSources();
        return true;
    }

    @OptIn(UnstableApi::class)
    fun mergeMediaSources(sourceVideo: MediaSource?, sourceAudio: MediaSource?, sourceSubs: MediaSource?): MediaSource? {
        val sources = listOf(sourceVideo, sourceAudio, sourceSubs).filter { it != null }.map { it!! }.toTypedArray()
        if(sources.size == 1) {
            Logger.i(TAG, "Using single source mode")
            return (sourceVideo ?: sourceAudio);
        }
        else if(sources.size >  1) {
            Logger.i(TAG, "Using multi source mode ${sources.size}")
            return MergingMediaSource(true, *sources);
        }
        else {
            Logger.i(TAG, "Using no sources loaded");
            stop();
            return null;
        }
    }


    @OptIn(UnstableApi::class)
    private fun reloadMediaSource(play: Boolean = false, resume: Boolean = true) {
        val player = exoPlayer ?: return
        cancelRecovery();
        val positionBefore = player.player.currentPosition;
        if(_mediaSource != null) {
            player.player.setMediaSource(_mediaSource!!);
            _toResume = resume;
            _didCallSourceChange = false;
            player.player.prepare()
            player.player.playWhenReady = play;
            if(resume)
                seekTo(positionBefore);
            else
                seekTo(0);
            this.onSourceChanged(lastVideoSource, lastAudioSource, resume);
        }
        else
            player.player.stop();
    }

    fun clear() {
        cancelRecovery();
        _fallbackJob?.cancel();
        _fallbackAttempts = 0;
        exoPlayer?.player?.stop();
        exoPlayer?.player?.clearMediaItems();
        setLoading(false)
        _swapIdVideo.incrementAndGet()
        _swapIdAudio.incrementAndGet()
        _lastVideoMediaSource = null;
        releaseRetiredSources();
        _lastAudioMediaSource = null;
        _lastSubtitleMediaSource = null;
        _mediaSource = null;
    }

    fun stop(){
        cancelRecovery();
        _fallbackJob?.cancel();
        exoPlayer?.player?.stop();
    }
    fun pause(){
        exoPlayer?.player?.pause();
    }
    open fun play(){
        val player = exoPlayer?.player ?: return;
        if (player.playerError != null) {
            cancelRecovery();
            prepareAfterError();
        }
        player.play();
    }

    private fun recoverPlayback() {
        val player = exoPlayer?.player ?: return;
        if (player.playerError != null && player.playWhenReady)
            prepareAfterError();
    }
    private fun prepareAfterError() {
        val player = exoPlayer?.player ?: return;
        val window = getLiveWindow();
        _liveResumeTime_ms = null;
        if (window != null && player.currentPosition == window.defaultPositionMs)
            player.seekToDefaultPosition();
        else if (window != null)
            _liveResumeTime_ms = getStartTime(window)?.plus(player.currentPosition);
        player.prepare();
    }
    private fun waitForConnection(): Boolean {
        if (exoPlayer?.player?.playWhenReady != true)
            return false;

        val isOnline = StateApp.instance.hasDefaultNetwork;
        val isValidated = StateApp.instance.isDefaultNetworkValidated;
        val retryDelay_ms = _recovery.onError(isOnline);
        Logger.i(TAG, "Connection error (isOnline=$isOnline, isValidated=$isValidated, retryDelay_ms=$retryDelay_ms)");
        if (isOnline && isValidated)
            StateApp.instance.recheckDefaultNetwork();
        if (retryDelay_ms != null) {
            _retryWakeLock.acquire(retryDelay_ms + 1_000);
            postDelayed(_recoverRunnable, retryDelay_ms);
        } else if (isValidated || _recovery.remainingMs == null)
            return false;

        setWaitingForConnection(true);
        return true;
    }

    fun seekToLive() {
        if (!isWaitingForConnection)
            play();
        _liveResumeTime_ms = null;
        exoPlayer?.player?.seekToDefaultPosition();
    }
    private fun seekToAvailable(window: Timeline.Window?, position_ms: Long) {
        val player = exoPlayer?.player ?: return;
        if (window != null && position_ms >= LIVE_START_MARGIN_MS)
            player.seekTo(position_ms.coerceAtMost(window.defaultPositionMs));
        else if (window != null && window.defaultPositionMs > LIVE_REWINDABLE_MS)
            player.seekTo(LIVE_START_MARGIN_MS);
        else
            player.seekToDefaultPosition();
    }
    private fun getStartTime(window: Timeline.Window): Long? =
        window.manifest as? Long ?: window.windowStartTimeMs.takeIf { it != C.TIME_UNSET };
    fun getHistoryPosition(video: IPlatformVideo, position_ms: Long): Long {
        val manifest = exoPlayer?.player?.currentManifest;
        val startsAtBeginning = manifest == 0L || (manifest as? HlsManifest)?.mediaPlaylist?.mediaSequence == 0L;
        return if (!video.isLive || startsAtBeginning) position_ms / 1000 else 0;
    }
    protected fun getBehindLive(window: Timeline.Window): Long? {
        val offset_ms = exoPlayer?.player?.currentLiveOffset ?: C.TIME_UNSET;
        val targetOffset_ms = window.liveConfiguration?.targetOffsetMs ?: C.TIME_UNSET;
        val hasOffset = offset_ms != C.TIME_UNSET && targetOffset_ms != C.TIME_UNSET;
        val behind_ms = if (hasOffset) offset_ms - targetOffset_ms else window.defaultPositionMs - position;
        val delay_ms = if (hasOffset) targetOffset_ms else window.durationMs - window.defaultPositionMs;
        return behind_ms.takeIf { it >= maxOf(5_000, delay_ms / 2) };
    }
    protected fun getLiveWindow(): Timeline.Window? {
        val player = exoPlayer?.player ?: return null;
        if (player.currentTimeline.isEmpty)
            return null;
        return player.currentTimeline.getWindow(player.currentMediaItemIndex, Timeline.Window()).takeIf { it.isLive && !it.isPlaceholder };
    }
    protected fun cancelRecovery() {
        removeCallbacks(_recoverRunnable);
        _recovery.reset();
        _liveResumeTime_ms = null;
        setWaitingForConnection(false);
    }
    private fun setWaitingForConnection(isWaiting: Boolean) {
        removeCallbacks(_recoverExpiredRunnable);
        val player = exoPlayer ?: return;
        if (isWaiting)
            _recovery.remainingMs?.let { postDelayed(_recoverExpiredRunnable, it) };
        if (player.isWaitingForConnection == isWaiting)
            return;

        player.isWaitingForConnection = isWaiting;
        _playerEventListener.updatePlaying();
        onWaitingForConnectionChanged.emit(isWaiting);
    }

    fun setVolume(volume: Float) {
        exoPlayer?.setVolume(volume);
    }

    protected open fun onSurfaceSizeChanged(width: Int, height: Int) {

    }

    @Suppress("DEPRECATION")
    protected open fun onPlayerError(error: PlaybackException) {
        if (StateApp.instance.hasDefaultNetwork && tryFallbackSource(error)) return;
        handlePlaybackError(error);
    }

    private fun tryFallbackSource(error: PlaybackException): Boolean {
        if (_fallbackJob?.isActive == true) return true;
        if (_fallbackAttempts >= MAX_SOURCE_FALLBACKS) return false;
        val source = listOfNotNull(
            lastVideoSource as? JSSource,
            lastAudioSource as? JSSource,
            (lastVideoSource as? JSDashManifestMergingRawSource)?.audio
        ).firstOrNull { it.hasFallbackSource } ?: return false;
        val scope = findViewTreeLifecycleOwner()?.lifecycle?.coroutineScope ?: return false;
        val player = exoPlayer ?: return false;
        val videoSwap = _swapIdVideo.get();
        val audioSwap = _swapIdAudio.get();
        fun isCurrent() = exoPlayer === player && _swapIdVideo.get() == videoSwap && _swapIdAudio.get() == audioSwap;

        _fallbackAttempts++;
        _fallbackJob = scope.launch {
            try {
                val fallback = withContext(Dispatchers.IO) { source.getFallbackSource() };
                if (!isCurrent()) return@launch;
                if (fallback == null) {
                    handlePlaybackError(error);
                    return@launch;
                }
                val video = VideoHelper.selectBestVideoSource(fallback,
                    Settings.instance.playback.getCurrentPreferredQualityPixelCount(), PREFERED_VIDEO_CONTAINERS);
                val audio = VideoHelper.selectBestAudioSource(fallback, PREFERED_AUDIO_CONTAINERS,
                    Settings.instance.playback.getPrimaryLanguage(context));
                if (video == null && audio == null) {
                    handlePlaybackError(error);
                    return@launch;
                }
                clearAudioTrackSelection();
                Logger.i(TAG, "Switching to plugin fallback source");
                swapSourcesInternal(video, audio, resume = true,
                    play = player.player.playWhenReady, keepSubtitles = true);
            } catch (cancelled: CancellationException) {
                throw cancelled;
            } catch (failure: Throwable) {
                Logger.w(TAG, "Failed to load plugin fallback source", failure);
                if (exoPlayer === player) handlePlaybackError(error);
            }
        };
        return true;
    }

    @Suppress("DEPRECATION")
    private fun handlePlaybackError(error: PlaybackException) {
        Logger.i(TAG, "onPlayerError error=$error error.errorCode=${error.errorCode} connectivityLoss, cause=${error.cause}");

        if(error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            Logger.e(TAG, "BehindLiveWindowException, " + error.message);
            seekToAvailable(getLiveWindow(), 0);
            exoPlayer?.player?.prepare();
            return;
        }
        if(error != null && error.cause is HlsPlaylistTracker.PlaylistStuckException) {
            Logger.e(TAG, "PlaylistStuckException");
            reloadMediaSource(true, true);
            UIDialogs.toast("Live playback error, reloading..");
            return;
        }

        when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> {
                Logger.w(TAG, "ERROR_CODE_IO_BAD_HTTP_STATUS ${error.cause?.javaClass?.simpleName}");
                if(error.cause is HttpDataSource.InvalidResponseCodeException) {
                    val cause = error.cause as HttpDataSource.InvalidResponseCodeException

                    Logger.w(TAG, null) {
                        "ERROR BAD HTTP ${cause.responseCode},\n" +
                                "Video Source: ${lastVideoSource?.toString()}\n" +
                                "Audio Source: ${lastAudioSource?.toString()}\n" +
                                "Dash: ${_lastGeneratedDash}"
                    };
                }
                onDatasourceError.emit(error);
            }
            //PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
            //PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            //PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            //PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
            //PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED -> {
                if (waitForConnection())
                    return;
            }
        }
        onPlaybackError.emit(error);
    }

    protected open fun onVideoSizeChanged(videoSize: VideoSize) {

    }
    protected open fun beforeSourceChanged() {

    }
    protected open fun onSourceChanged(videoSource: IVideoSource?, audioSource: IAudioSource? = null, resume: Boolean = true) { }

    protected open fun onIsPlayingChanged(playing: Boolean) {

    }
    protected open fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_READY)
            _recovery.onReady();
        if (playbackState != Player.STATE_IDLE)
            setWaitingForConnection(false);
    }

    protected open fun setLoading(isLoading: Boolean) { }
    protected open fun setLoading(expectedDurationMs: Int) { }

    companion object {
        private const val MAX_SOURCE_FALLBACKS = 3;
        private const val LIVE_START_MARGIN_MS = 10_000L;
        private const val LIVE_REWINDABLE_MS = 5 * 60_000L;
        val DEFAULT_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; rv:91.0) Gecko/20100101 Firefox/91.0";
        private const val SABR_BACKOFF_UI_THRESHOLD_MS = 1500L;
        const val SABR_CALL_TIMEOUT_MS = 0L;
        const val SABR_READ_TIMEOUT_MS = 30000L;

        val PREFERED_VIDEO_CONTAINERS_MP4Pref = arrayOf("video/mp4", "video/webm", "video/3gpp");
        val PREFERED_VIDEO_CONTAINERS_WEBMPref = arrayOf("video/webm", "video/mp4", "video/3gpp");
        val PREFERED_VIDEO_CONTAINERS: Array<String> get() { return if(Settings.instance.playback.preferWebmVideo)
            PREFERED_VIDEO_CONTAINERS_WEBMPref else PREFERED_VIDEO_CONTAINERS_MP4Pref }

        val PREFERED_AUDIO_CONTAINERS_MP4Pref = arrayOf("audio/mp3", "audio/mp4", "audio/webm", "audio/opus");
        val PREFERED_AUDIO_CONTAINERS_WEBMPref = arrayOf("audio/webm", "audio/opus", "audio/mp3", "audio/mp4");
        val PREFERED_AUDIO_CONTAINERS: Array<String> get() { return if(Settings.instance.playback.preferWebmAudio)
            PREFERED_AUDIO_CONTAINERS_WEBMPref else PREFERED_AUDIO_CONTAINERS_MP4Pref }

        val SUPPORTED_SUBTITLES = hashSetOf("text/vtt", "application/x-subrip");
    }
}
