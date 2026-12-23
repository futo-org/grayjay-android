package com.futo.platformplayer.services

import android.os.Bundle
import android.os.SystemClock
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaDescriptionCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.media.MediaBrowserServiceCompat
import androidx.media.utils.MediaConstants
import com.futo.platformplayer.BuildConfig
import com.futo.platformplayer.R
import com.futo.platformplayer.api.media.models.contents.IPlatformContent
import com.futo.platformplayer.api.media.models.video.IPlatformVideo
import com.futo.platformplayer.api.media.structures.IPager
import com.futo.platformplayer.logging.Logger
import com.futo.platformplayer.receivers.MediaControlReceiver
import com.futo.platformplayer.states.StateApp
import com.futo.platformplayer.states.StateCache
import com.futo.platformplayer.states.StateDownloads
import com.futo.platformplayer.states.StateHistory
import com.futo.platformplayer.states.StatePlatform
import com.futo.platformplayer.states.StatePlayer
import com.futo.platformplayer.states.StatePlaylists
import com.futo.platformplayer.stores.FragmentedStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Android Auto support for MediaPlaybackService: the browse tree, search, and starting playback from the car.
 * Playback goes through the app's normal queue and player, so it needs MainActivity to be running.
 * Off in the Play Store build. To turn it off everywhere, set ENABLED to false.
 */
class AndroidAutoBrowser(private val _service: MediaPlaybackService, private val _session: MediaSessionCompat) {
    private var _pendingResume: Pair<String, Long>? = null
    //True while the previous video still plays, when "playing" doesn't mean yet that the new one has started
    private var _previousPlaying = false
    private var _connected = false
    //Counts the selections from the car, so one that loads slowly can't replace a later one
    private var _request = 0
    //Query, results and time of the last search
    private var _lastSearch: Triple<String, List<IPlatformVideo>, Long>? = null

    fun getRoot(clientPackageName: String): MediaBrowserServiceCompat.BrowserRoot? {
        //Only Android Auto, so other media browsers (e.g. System UI media resumption) behave as before
        if (!ENABLED || clientPackageName != ANDROID_AUTO_PACKAGE)
            return null
        _connected = true
        return MediaBrowserServiceCompat.BrowserRoot(ROOT_ID, Bundle().apply {
            putBoolean(MediaConstants.BROWSER_SERVICE_EXTRAS_KEY_SEARCH_SUPPORTED, true)
        })
    }

    fun loadChildren(parentId: String, result: MediaBrowserServiceCompat.Result<MutableList<MediaBrowserCompat.MediaItem>>) = safely {
        //Detached first, so a failure below leaves Android Auto loading instead of crashing the app
        result.detach()
        if (parentId == ROOT_ID) {
            result.sendResult(mutableListOf(
                browsableItem(SUBSCRIPTIONS_ID, _service.getString(R.string.subscriptions)),
                browsableItem(DOWNLOADS_ID, _service.getString(R.string.downloads)),
                browsableItem(WATCH_LATER_ID, _service.getString(R.string.watch_later)),
                browsableItem(PLAYLISTS_ID, _service.getString(R.string.playlists))
            ))
            return@safely
        }
        if (!isAppReady()) {
            result.sendResult(mutableListOf())
            return@safely
        }
        StateApp.instance.scope.launch(Dispatchers.IO) {
            val items = try {
                when {
                    //The cached feed the Subscriptions tab shows, so this doesn't fetch every channel
                    parentId == SUBSCRIPTIONS_ID -> StateCache.instance.getSubscriptionCachePager().getResults()
                        .filterIsInstance<IPlatformVideo>().map { playableItem(parentId, it) }
                    parentId == PLAYLISTS_ID -> StatePlaylists.instance.getPlaylists().map { browsableItem(PLAYLIST_PREFIX + it.id, it.name) }
                    //shortcut: long lists are cut off so they fit through Binder, add paging if people need more
                    else -> getVideos(parentId)?.take(MAX_ITEMS)?.map { playableItem(parentId, it) }
                }?.toMutableList()
            } catch (e: Throwable) {
                Logger.e(TAG, "Failed to load $parentId", e)
                null
            }
            withContext(Dispatchers.Main) {
                safely { result.sendResult(items) }
            }
        }
    }

    fun search(query: String, result: MediaBrowserServiceCompat.Result<MutableList<MediaBrowserCompat.MediaItem>>) = safely {
        result.detach()
        if (!isAppReady()) {
            result.sendResult(mutableListOf())
            return@safely
        }
        search(query) { videos -> result.sendResult(videos.map { playableItem(SEARCH_ID, it) }.toMutableList()) }
    }

    fun playFromMediaId(mediaId: String?) = safely {
        if (!ENABLED || mediaId == null || !isAppReady()) return@safely
        val request = ++_request
        val parentId = mediaId.substringBefore(MEDIA_ID_SEPARATOR)
        val url = mediaId.substringAfter(MEDIA_ID_SEPARATOR)
        //Search and subscription results change between loads, so these play from the URL instead of a list position
        if (parentId == SEARCH_ID || parentId == SUBSCRIPTIONS_ID) {
            playUrl(url, request)
            return@safely
        }
        val videos = getVideos(parentId) ?: return@safely
        val index = videos.indexOfFirst { it.url == url }
        if (index >= 0)
            play(parentId, videos, index)
    }

    fun playFromSearch(query: String?) = safely {
        if (!ENABLED) return@safely
        val request = ++_request
        if (query.isNullOrBlank()) {
            MediaControlReceiver.onPlayReceived.emit();
            return@safely
        }
        if (!isAppReady()) return@safely
        search(query) { videos ->
            if (request == _request && videos.isNotEmpty())
                play(SEARCH_ID, videos, 0)
        }
    }

    //While the player loads another video it reports STATE_NONE. Android Auto then gives up on the selection or leaves the playing screen,
    //so once Android Auto has connected, report buffering until the player has the new video.
    //shortcut: a video that fails to load keeps showing as buffering, because the player doesn't report the failure here
    fun sessionState(state: Int): Int {
        val loading = StatePlayer.instance.currentVideo
        return if (_connected && state == PlaybackStateCompat.STATE_NONE && loading != null && loading.url != _service.currentVideoUrl)
            PlaybackStateCompat.STATE_BUFFERING
        else state
    }

    //Called by the service whenever the player reports its state
    fun onPlaybackStateChanged(state: Int) = safely {
        val resume = _pendingResume ?: return@safely
        if (state != PlaybackStateCompat.STATE_PLAYING)
            _previousPlaying = false
        else if (!_previousPlaying && _service.currentVideoUrl == resume.first) {
            _pendingResume = null
            MediaControlReceiver.onSeekToReceived.emit(resume.second * 1000)
        }
    }

    //Next and previous from the car. Returns true when handled here, false for the player's normal behaviour.
    //Previous restarts the video, as other players in a car do, and goes back one only in the video's first seconds.
    //With a single video queued, the player would load that same video again: previous restarts it instead, and next does nothing.
    fun skip(previous: Boolean): Boolean {
        try {
            if (!ENABLED || _session.currentControllerInfo.packageName != ANDROID_AUTO_PACKAGE)
                return false
            val single = StatePlayer.instance.queueSize <= 1
            //Not while a video loads: the session then still has the position of the one before
            val state = _session.controller?.playbackState
            val started = when (state?.state) {
                //The session gets the position with each state change, so add the time played since
                PlaybackStateCompat.STATE_PLAYING -> state.position + SystemClock.elapsedRealtime() - state.lastPositionUpdateTime > RESTART_MS
                PlaybackStateCompat.STATE_PAUSED -> state.position > RESTART_MS
                else -> false
            }
            if (previous && (single || started)) {
                MediaControlReceiver.onSeekToReceived.emit(0)
                return true
            }
            return !previous && single && !StatePlayer.instance.autoplay
        } catch (e: Throwable) {
            Logger.e(TAG, "Android Auto failed", e)
            return false
        }
    }

    //A selection still loading when the service ends doesn't start playing afterwards
    fun onDestroy() {
        _request++
    }

    //Called once MainActivity is up, so Android Auto reloads lists it got while the app wasn't running
    fun onAppStarted() = safely {
        if (_session.controller?.playbackState?.state == PlaybackStateCompat.STATE_ERROR)
            _session.setPlaybackState(_service.buildPlaybackState(PlaybackStateCompat.STATE_NONE, 0))
        listOf(SUBSCRIPTIONS_ID, DOWNLOADS_ID, WATCH_LATER_ID, PLAYLISTS_ID).forEach { _service.notifyChildrenChanged(it) }
    }

    //A failure in Android Auto must never take the rest of the app down
    private inline fun safely(block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            Logger.e(TAG, "Android Auto failed", e)
        }
    }

    //Also tells Android Auto to show "open Grayjay" when it isn't
    private fun isAppReady(): Boolean {
        if (FragmentedStorage.isInitialized && StateApp.instance.isMainActive)
            return true
        setError(_service.getString(R.string.android_auto_open_app))
        return false
    }

    private fun setError(message: String) {
        _session.setPlaybackState(PlaybackStateCompat.Builder()
            .setState(PlaybackStateCompat.STATE_ERROR, 0, 0f)
            .setErrorMessage(PlaybackStateCompat.ERROR_CODE_APP_ERROR, message)
            .build())
    }

    private fun getVideos(parentId: String): List<IPlatformVideo>? = when {
        parentId == DOWNLOADS_ID -> StateDownloads.instance.getDownloadedVideos()
        parentId == WATCH_LATER_ID -> StatePlaylists.instance.getWatchLater()
        parentId.startsWith(PLAYLIST_PREFIX) -> StatePlaylists.instance.getPlaylist(parentId.removePrefix(PLAYLIST_PREFIX))?.videos
        else -> null
    }

    private fun setLoading(video: IPlatformVideo?) {
        //Android Auto shows "Getting your selection" until the session shows a new item, and reports a failed selection after a few seconds.
        //The player replaces this with its own metadata and state once the video has loaded.
        _session.isActive = true
        _session.setMetadata(MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, video?.name ?: _service.getString(R.string.loading))
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, video?.author?.name)
            .build())
        _session.setPlaybackState(_service.buildPlaybackState(PlaybackStateCompat.STATE_BUFFERING, 0))
    }

    private fun play(parentId: String, videos: List<IPlatformVideo>, index: Int) {
        val video = videos[index]
        val playing = _service.currentVideoUrl == video.url
        _pendingResume = null
        if (!playing) {
            //Continue where it was left off, unless it was (nearly) finished; the seek happens once the player starts playing.
            //In the app this is the "Resume at" button, which would need a tap on the phone.
            val position = StateHistory.instance.getHistoryPosition(video.url)
            if (!video.isLive && position > 10 && (video.duration <= 0 || position < video.duration - 30)) {
                _pendingResume = Pair(video.url, position)
                //The player announces a video whose details are loaded already before it stops the previous one
                _previousPlaying = _session.controller?.playbackState?.state == PlaybackStateCompat.STATE_PLAYING
            }
        }

        //Also when the video already plays, so next and previous move through the list it was picked from.
        //MainActivity doesn't load it again then.
        val playlist = if (parentId.startsWith(PLAYLIST_PREFIX)) StatePlaylists.instance.getPlaylist(parentId.removePrefix(PLAYLIST_PREFIX)) else null
        if (playlist != null)
            StatePlayer.instance.setPlaylist(playlist, index)
        else
            StatePlayer.instance.setQueueWithPosition(videos, if (parentId == WATCH_LATER_ID) StatePlayer.TYPE_WATCHLATER else StatePlayer.TYPE_QUEUE, index)

        if (playing) {
            //The player ignores loading the video it already has, so just resume it and put its title back
            _service.updateMediaSession(null)
            MediaControlReceiver.onPlayReceived.emit();
        }
        //After the queue change, because during it the player reports the previous video once more.
        //Skipped when the player has the new video already (downloads load at once).
        else if (_service.currentVideoUrl != video.url) {
            _service.forgetCurrentVideo()
            setLoading(video)
        }
        //Same as the player's Background button: audio only, and keeps playing while the app is in the background
        MediaControlReceiver.onBackgroundReceived.emit();
    }

    private fun playUrl(url: String, request: Int) {
        setLoading(null)
        StateApp.instance.scope.launch(Dispatchers.IO) {
            val video = try {
                StatePlatform.instance.getContentDetails(url).await() as? IPlatformVideo
            } catch (e: Throwable) {
                Logger.e(TAG, "Failed to load a video from the car", e)
                null
            }
            withContext(Dispatchers.Main) {
                safely {
                    if (request != _request)
                        return@safely
                    if (video != null)
                        play(SEARCH_ID, listOf(video), 0)
                    else
                        setError(_service.getString(R.string.failed_to_load_video))
                }
            }
        }
    }

    private fun search(query: String, onResult: (List<IPlatformVideo>) -> Unit) {
        //Android Auto searches again when the user comes back to the results. A new search takes as long and returns them in another order.
        val last = _lastSearch
        if (last != null && last.first == query && SystemClock.elapsedRealtime() - last.third < SEARCH_REUSE_MS) {
            onResult(last.second)
            return
        }
        StateApp.instance.scope.launch(Dispatchers.IO) {
            //Waits for every plugin, but at most SEARCH_TIMEOUT_MS: Android Auto gives up after about 10 seconds.
            //Plugins still searching then are left out, and a search that hangs in a plugin isn't waited for.
            val plugins = CoroutineScope(Dispatchers.IO)
            var complete = false
            val videos = try {
                var pager: IPager<IPlatformContent>? = null
                complete = withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
                    pager = StatePlatform.instance.searchRefresh(plugins, query)
                    plugins.coroutineContext.job.children.toList().joinAll()
                } != null
                pager?.getResults()?.filterIsInstance<IPlatformVideo>() ?: listOf()
            } catch (e: Throwable) {
                Logger.e(TAG, "Search from the car failed", e)
                listOf()
            } finally {
                plugins.cancel()
            }
            Logger.i(TAG, "Search from the car: ${videos.size} videos, complete: $complete")
            withContext(Dispatchers.Main) {
                //Only complete results, so a search that hit the time limit is done again next time
                if (complete && videos.isNotEmpty())
                    _lastSearch = Triple(query, videos, SystemClock.elapsedRealtime())
                safely { onResult(videos) }
            }
        }
    }

    private fun browsableItem(id: String, title: String) = MediaBrowserCompat.MediaItem(
        MediaDescriptionCompat.Builder().setMediaId(id).setTitle(title).build(),
        MediaBrowserCompat.MediaItem.FLAG_BROWSABLE)

    private fun playableItem(parentId: String, video: IPlatformVideo): MediaBrowserCompat.MediaItem {
        //Watch progress, shown by Android Auto as a bar on the item
        val position = StateHistory.instance.getHistoryPosition(video.url)
        val extras = Bundle()
        if (position > 0 && video.duration > 0) {
            extras.putInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_COMPLETION_STATUS,
                if (StateHistory.instance.isHistoryWatched(video.url, video.duration)) MediaConstants.DESCRIPTION_EXTRAS_VALUE_COMPLETION_STATUS_FULLY_PLAYED
                else MediaConstants.DESCRIPTION_EXTRAS_VALUE_COMPLETION_STATUS_PARTIALLY_PLAYED)
            extras.putDouble(MediaConstants.DESCRIPTION_EXTRAS_KEY_COMPLETION_PERCENTAGE, (position.toDouble() / video.duration).coerceIn(0.0, 1.0))
        }
        return MediaBrowserCompat.MediaItem(
            MediaDescriptionCompat.Builder()
                .setMediaId(parentId + MEDIA_ID_SEPARATOR + video.url)
                .setTitle(video.name)
                .setSubtitle(video.author.name)
                .setExtras(extras)
                .build(),
            MediaBrowserCompat.MediaItem.FLAG_PLAYABLE)
    }

    companion object {
        private const val TAG = "AndroidAutoBrowser"
        //Off in the Play Store build, where Android Auto support would need Google's review.
        //Set to false to switch Android Auto off everywhere: it can then no longer browse or start anything.
        val ENABLED = !BuildConfig.IS_PLAYSTORE_BUILD
        //The session actions only Android Auto uses
        val ACTIONS = if (ENABLED) PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID or PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH else 0L
        private const val ANDROID_AUTO_PACKAGE = "com.google.android.projection.gearhead"
        private const val MEDIA_ID_SEPARATOR = '|'
        private const val ROOT_ID = "root"
        private const val SUBSCRIPTIONS_ID = "subscriptions"
        private const val DOWNLOADS_ID = "downloads"
        private const val WATCH_LATER_ID = "watchlater"
        private const val PLAYLISTS_ID = "playlists"
        private const val PLAYLIST_PREFIX = "playlist:"
        private const val SEARCH_ID = "search"
        private const val MAX_ITEMS = 500
        private const val SEARCH_REUSE_MS = 10 * 60 * 1000L
        private const val SEARCH_TIMEOUT_MS = 8000L
        private const val RESTART_MS = 5000L
    }
}
