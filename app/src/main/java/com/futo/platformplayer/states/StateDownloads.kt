package com.futo.platformplayer.states

import android.content.ContentResolver
import android.content.Intent
import android.content.Context
import android.net.Uri
import android.os.StatFs
import androidx.documentfile.provider.DocumentFile
import com.futo.platformplayer.R
import com.futo.platformplayer.Settings
import com.futo.platformplayer.UIDialogs
import com.futo.platformplayer.activities.IWithResultLauncher
import com.futo.platformplayer.api.http.ManagedHttpClient
import com.futo.platformplayer.api.media.PlatformID
import com.futo.platformplayer.api.media.models.modifier.IRequestModifier
import com.futo.platformplayer.api.media.models.streams.sources.IAudioSource
import com.futo.platformplayer.api.media.models.streams.sources.IAudioUrlSource
import com.futo.platformplayer.api.media.models.streams.sources.IVideoSource
import com.futo.platformplayer.api.media.models.streams.sources.IVideoUrlSource
import com.futo.platformplayer.api.media.models.streams.sources.LocalAudioSource
import com.futo.platformplayer.api.media.models.streams.sources.LocalSubtitleSource
import com.futo.platformplayer.api.media.models.streams.sources.LocalVideoSource
import com.futo.platformplayer.api.media.models.streams.sources.SubtitleRawSource
import com.futo.platformplayer.api.media.models.subtitles.ISubtitleSource
import com.futo.platformplayer.api.media.models.video.IPlatformVideo
import com.futo.platformplayer.api.media.models.video.IPlatformVideoDetails
import com.futo.platformplayer.constructs.Event0
import com.futo.platformplayer.downloads.DownloadFiles
import com.futo.platformplayer.downloads.ExportType
import com.futo.platformplayer.downloads.PlaylistDownloadDescriptor
import com.futo.platformplayer.downloads.PlaylistDownloadState
import com.futo.platformplayer.downloads.PlaylistExportSync
import com.futo.platformplayer.downloads.PlaylistExportDescriptor
import com.futo.platformplayer.downloads.VideoDownload
import com.futo.platformplayer.downloads.VideoExport
import com.futo.platformplayer.downloads.VideoLocal
import com.futo.platformplayer.logging.Logger
import com.futo.platformplayer.models.DiskUsage
import com.futo.platformplayer.models.Playlist
import com.futo.platformplayer.models.PlaylistDownloaded
import com.futo.platformplayer.services.DownloadService
import com.futo.platformplayer.share
import com.futo.platformplayer.stores.FragmentedStorage
import com.futo.platformplayer.stores.v2.ManagedStore
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/***
 * Used to maintain downloads
 */
class StateDownloads {
    private val _downloadsDirectory: File = FragmentedStorage.getOrCreateDirectory("downloads");
    private val _downloadsStat = StatFs(_downloadsDirectory.absolutePath);

    private val _downloaded = FragmentedStorage.storeJson<VideoLocal>("downloaded")
        .withOnModified({
            synchronized(_downloadedSet) {
                if(!_downloadedSet.contains(it.id))
                    _downloadedSet.add(it.id);
            }
        }, {
            synchronized(_downloadedSet) {
                if(_downloadedSet.contains(it.id))
                    _downloadedSet.remove(it.id);
            }
        })
        .load()
        .apply { afterLoadingDownloaded(this) };
    private val _downloading = FragmentedStorage.storeJson<VideoDownload>("downloading")
        .load().apply {
            for(video in this.getItems())
                video.changeState(VideoDownload.State.QUEUED);
        };
    private val _downloadPlaylists = FragmentedStorage.storeJson<PlaylistDownloadDescriptor>("playlistDownloads")
        .load();
    private val _exportPlaylists = FragmentedStorage.storeJson<PlaylistExportDescriptor>("playlistExports")
        .load();

    private val _exportMutex = Mutex()
    private val _exportJobs = mutableMapOf<String, MutableSet<Job>>()
    private val _exportStates = mutableMapOf<String, PlaylistExportState>()

    private lateinit var _downloadedSet: HashSet<PlatformID>;

    val onDownloadsChanged = Event0();
    val onDownloadedChanged = Event0();

    private fun afterLoadingDownloaded(v: ManagedStore<VideoLocal>) {
        _downloadedSet = HashSet(v.getItems().map { it.id });
    }

    fun getTotalUsage(reload: Boolean): DiskUsage {
        if(reload)
            _downloadsStat.restat(_downloadsDirectory.absolutePath);
        val usage = _downloadsDirectory.listFiles()?.sumOf { it.length() } ?: 0;
        val available = _downloadsStat.availableBytes;
        return DiskUsage(usage, available);
    }

    fun getCachedVideo(id: PlatformID): VideoLocal? {
        return _downloaded.findItem  { it.id.equals(id) };
    }
    fun updateCachedVideo(vid: VideoLocal) {
        Logger.i("StateDownloads", "Updating local video ${vid.name}");
        _downloaded.save(vid);
        onDownloadedChanged.emit();
        for (descriptor in _exportPlaylists.getItems()) {
            if (StatePlaylists.instance.getPlaylist(descriptor.playlistId)?.videos?.any { PlaylistExportSync.matchesDownload(it, vid) } == true)
                syncPlaylistExport(descriptor.playlistId)
        }
    }
    fun deleteCachedVideo(id: PlatformID) {
        Logger.i("StateDownloads", "Deleting local video ${id.value}");
        val downloaded = getCachedVideo(id);
        if(downloaded != null) {
            _downloaded.delete(downloaded);
        }
        onDownloadedChanged.emit();
    }

    fun isDownloaded(id: PlatformID): Boolean {
        synchronized(_downloadedSet) {
            return _downloadedSet.contains(id);
        }
    }

    /** True when [item] has its video or audio files on disk. A record with no files or empty files does not count. */
    fun isOnDisk(item: VideoLocal): Boolean =
        DownloadFiles.allOnDisk(item.videoSource.map { it.filePath } + item.audioSource.map { it.filePath });

    /** True when the video with [id] is downloaded and its files are on disk. */
    fun isVideoOnDisk(id: PlatformID): Boolean = getCachedVideo(id)?.let { isOnDisk(it) } ?: false;

    /** Removes the sources of [item] whose files are missing or empty, so a new download can replace them. */
    fun dropMissingSources(item: VideoLocal) {
        item.videoSource = ArrayList(item.videoSource.filter { DownloadFiles.isOnDisk(File(it.filePath)) });
        item.audioSource = ArrayList(item.audioSource.filter { DownloadFiles.isOnDisk(File(it.filePath)) });
        item.subtitlesSources = ArrayList(item.subtitlesSources.filter { File(it.filePath).isFile });
    }

    /** Videos of a playlist ([groupType] [VideoDownload.GROUP_PLAYLIST]) or of Watch later. Null if the playlist is not found. */
    private fun getGroupVideos(groupType: String, playlistId: String): List<IPlatformVideo>? =
        if (groupType == VideoDownload.GROUP_WATCHLATER) StatePlaylists.instance.getWatchLater()
        else StatePlaylists.instance.getPlaylist(playlistId)?.videos;

    /** Per-video download state of a playlist, from the files on disk. */
    fun getPlaylistDownloadState(groupType: String, playlistId: String): PlaylistDownloadState<IPlatformVideo> {
        val videos = getGroupVideos(groupType, playlistId) ?: listOf();
        val isDownloading = getDownloading().any { it.groupType == groupType && it.groupID == playlistId };
        return PlaylistDownloadState.of(videos, { it.url }, { isVideoOnDisk(it.id) }, isPlaylistCached(playlistId), isDownloading);
    }

    /**
     * Downloads only the videos of a playlist download that have no files on disk; videos on disk stay as they are.
     * Videos that failed before are tried again. Returns the number of missing videos.
     */
    fun downloadMissing(groupType: String, playlistId: String): Int {
        val descriptor = getPlaylistDownload(playlistId) ?: return 0;
        val state = getPlaylistDownloadState(groupType, playlistId);
        val missingUrls = state.missing.map { it.url }.toHashSet();
        synchronized(descriptor.preventDownload) {
            descriptor.preventDownload.removeAll { missingUrls.contains(it) };
        }
        savePlaylistDownload(descriptor);
        Logger.i(TAG, "Downloading ${state.missing.size} missing of ${state.total} videos for playlist [$playlistId]");

        if (groupType == VideoDownload.GROUP_WATCHLATER)
            continueDownloadWatchLater(descriptor, true);
        else {
            val playlist = StatePlaylists.instance.getPlaylist(playlistId) ?: return 0;
            continueDownload(descriptor, playlist, true);
        }

        //Queued videos with an error (for example a write error) start again too.
        if (state.missing.isNotEmpty() && Settings.instance.downloads.shouldDownload())
            StateApp.withContext { DownloadService.getOrCreateService(it); };
        return state.missing.size;
    }

    fun getWatchLaterDescriptor(): PlaylistDownloadDescriptor? {
        return _downloadPlaylists.getItems().find { it.id == VideoDownload.GROUP_WATCHLATER };
    }
    fun getCachedPlaylists(): List<PlaylistDownloaded> {
        return _downloadPlaylists.getItems()
            .map { Pair(it, StatePlaylists.instance.getPlaylist(it.id)) }
            .filter { it.second != null }
            .map { PlaylistDownloaded(it.first, it.second!!) }
            .toList();
    }
    fun hasCachedPlaylist(playlistId: String): Boolean {
        return _downloadPlaylists.hasItem {  it.id == playlistId };
    }
    fun getCachedPlaylist(playlistId: String): PlaylistDownloaded? {
        val descriptor = getPlaylistDownload(playlistId) ?: return null;
        val playlist = StatePlaylists.instance.getPlaylist(playlistId) ?: return null;
        return PlaylistDownloaded(descriptor, playlist);
    }
    fun getPlaylistDownload(playlistId: String): PlaylistDownloadDescriptor? {
        return _downloadPlaylists.findItem { it.id == playlistId };
    }
    fun savePlaylistDownload(playlistDownload: PlaylistDownloadDescriptor) {
        synchronized(playlistDownload.preventDownload) {
            _downloadPlaylists.save(playlistDownload);
        }
    }
    fun deleteCachedPlaylist(id: String) {
        removeExportPlaylist(id)
        val pdl = getPlaylistDownload(id);
        if(pdl != null)
            _downloadPlaylists.delete(pdl);
        if(id == VideoDownload.GROUP_WATCHLATER) {
            getDownloading().filter { it.groupType == VideoDownload.GROUP_WATCHLATER && it.groupID == id }
                .forEach { removeDownload(it) };
            getDownloadedVideos().filter { it.groupType == VideoDownload.GROUP_WATCHLATER && it.groupID == id }
                .forEach { deleteCachedVideo(it.id) };
        }
        else {
            getDownloading().filter { it.groupType == VideoDownload.GROUP_PLAYLIST && it.groupID == id }
                .forEach { removeDownload(it) };
            getDownloadedVideos().filter { it.groupType == VideoDownload.GROUP_PLAYLIST && it.groupID == id }
                .forEach { deleteCachedVideo(it.id) };
        }
    }

    fun getDownloadedVideos(): List<VideoLocal> {
        return _downloaded.getItems();
    }
    fun getDownloadedVideosPlaylist(str: String): List<VideoLocal> {
        val videos = _downloaded.findItems { it.groupID == str };
        return videos;
    }

    fun getDownloadPlaylists(): List<PlaylistDownloadDescriptor> {
        return _downloadPlaylists.getItems();
    }

    fun getExportPlaylist(id: String): PlaylistExportDescriptor? {
        return _exportPlaylists.findItem { it.playlistId == id };
    }
    fun getPlaylistExportState(id: String): PlaylistExportState = synchronized(_exportJobs) {
        if (_exportJobs[id]?.isNotEmpty() == true) PlaylistExportState.EXPORTING
        else _exportStates[id] ?: PlaylistExportState.PENDING
    }

    fun removeExportPlaylist(id: String): PlaylistExportDescriptor? {
        val item = getExportPlaylist(id);
        if (item != null) {
            _exportPlaylists.delete(item)
            val jobs = synchronized(_exportJobs) {
                _exportStates.remove(id)
                _exportJobs.remove(id)?.toList().orEmpty()
            }
            jobs.forEach { it.cancel(CancellationException("Playlist export sync stopped")) }
            onDownloadsChanged.emit()
        }
        return item;
    }

    fun isPlaylistCached(id: String): Boolean {
        return getDownloadPlaylists().any{it.id == id};
    }

    fun getDownloading(): List<VideoDownload> {
        return _downloading.getItems();
    }
    fun updateDownloading(download: VideoDownload) {
        _downloading.save(download, false, true);
    }


    fun removeDownload(download: VideoDownload) {
        download.isCancelled = true;
        download.cleanup();
        _downloading.delete(download);
        onDownloadsChanged.emit();
    }
    fun preventPlaylistDownload(download: VideoDownload) {
        if(download.video != null && download.groupID != null && download.groupType == VideoDownload.GROUP_PLAYLIST) {
            getPlaylistDownload(download.groupID!!)?.let {
                synchronized(it.preventDownload) {
                    if(download.video?.url != null && !it.preventDownload.contains(download.video!!.url)) {
                        it.preventDownload.add(download.video!!.url);
                        savePlaylistDownload(it);
                        Logger.w(TAG, "Preventing further download attempts in playlist [${it.id}] for [${download.name}]:${download.video?.url}");
                    }
                }
            }
        }
    }

    fun checkForDownloadsTodos() {
        val hasPlaylistChanged = checkForOutdatedPlaylists();
        val hasDownloads = _downloading.hasItems();

        if((hasPlaylistChanged || hasDownloads) && Settings.instance.downloads.shouldDownload())
            StateApp.withContext {
                DownloadService.getOrCreateService(it);
            }
    }

    fun checkForOutdatedPlaylistVideos(playlistId: String) {
        val playlistVideos = if(playlistId == VideoDownload.GROUP_WATCHLATER)
            (if(getWatchLaterDescriptor() != null) StatePlaylists.instance.getWatchLater() else listOf())
        else
            getCachedPlaylist(playlistId)?.playlist?.videos ?: return;
        val playlistVideosDownloaded = getDownloadedVideosPlaylist(playlistId);
        val urls = playlistVideos.map { it.url }.toHashSet();
        for(item in playlistVideosDownloaded) {
            if(!urls.contains(item.url)) {
                Logger.i(TAG, "Playlist [${playlistId}] deleting removed video [${item.name}]");
                deleteCachedVideo(item.id);
            }
        }
    }
    fun checkForOutdatedPlaylists(): Boolean {
        var hasChanged = false;
        val playlistsDownloaded = getCachedPlaylists();
        for(playlist in playlistsDownloaded) {
            val playlistDownload = getPlaylistDownload(playlist.playlist.id) ?: continue;
            val toIgnore = playlistDownload.getPreventDownloadList();
            val missingVideoCount = playlist.playlist.videos.count { !toIgnore.contains(it.url) && getCachedVideo(it.id) == null };
            if(missingVideoCount > 0) {
                Logger.i(TAG, "Found new videos (${missingVideoCount}) on playlist [${playlist.playlist.name}] to download");
                continueDownload(playlistDownload, playlist.playlist);
                hasChanged = true;
            }
            else {
                Logger.v(TAG, "Offline playlist [${playlist.playlist.name}] is up to date");
            }
        }
        val downloadWatchLater = getWatchLaterDescriptor();
        if(downloadWatchLater != null) {
            continueDownloadWatchLater(downloadWatchLater);
        }
        return hasChanged;
    }

    /** [includeMissingFiles]: also download videos that have a record but no files on disk (only on a user action, so a background check does not queue them all again). */
    fun continueDownloadWatchLater(playlistDownload: PlaylistDownloadDescriptor, includeMissingFiles: Boolean = false) {
        var hasNew = false;
        val watchLater = StatePlaylists.instance.getWatchLater();
        for(item in watchLater) {
            val existing = getCachedVideo(item.id);

            if(!playlistDownload.shouldDownload(item)) {
                Logger.i(TAG, "Not downloading for watchlater [${playlistDownload.id}] Video [${item.name}]:${item.url}")
                continue;
            }
            if(existing != null && existing.groupID == null) {
                existing.groupID = VideoDownload.GROUP_WATCHLATER;
                existing.groupType = VideoDownload.GROUP_WATCHLATER;
                _downloaded.save(existing);
            }
            if(PlaylistDownloadState.needsDownload(existing != null, existing != null && isOnDisk(existing), includeMissingFiles)) {
                val ongoingDownload = getDownloading().find { it.id.value == item.id.value && it.id.value != null };
                if(ongoingDownload != null) {
                    Logger.i(TAG, "New watchlater video (already downloading) ${item.name}");
                    ongoingDownload.groupID = VideoDownload.GROUP_WATCHLATER;
                    ongoingDownload.groupType = VideoDownload.GROUP_WATCHLATER;
                    updateDownloading(ongoingDownload);
                }
                else {
                    Logger.i(TAG, "New watchlater video ${item.name}");
                    download(VideoDownload(item, playlistDownload.targetPxCount, playlistDownload.targetBitrate, true)
                        .withGroup(VideoDownload.GROUP_WATCHLATER, VideoDownload.GROUP_WATCHLATER), false);
                    hasNew = true;
                }
            }
            else
                Logger.i(TAG, "New watchlater video (already downloaded) ${item.name}");
        }
        if(watchLater.isNotEmpty() && Settings.instance.downloads.shouldDownload()) {
            if(hasNew) {
                UIDialogs.toast("Downloading [Watch Later]")
                StateApp.withContext {
                    DownloadService.getOrCreateService(it);
                }
            }
            onDownloadsChanged.emit();
        }
    }
    /** [includeMissingFiles]: also download videos that have a record but no files on disk (only on a user action, so a background check does not queue them all again). */
    fun continueDownload(playlistDownload: PlaylistDownloadDescriptor, playlist: Playlist, includeMissingFiles: Boolean = false) {
        var hasNew = false;
        for(item in playlist.videos) {
            val existing = getCachedVideo(item.id);

            if(!playlistDownload.shouldDownload(item)) {
                Logger.i(TAG, "Not downloading for playlist [${playlistDownload.id}] Video [${item.name}]:${item.url}")
                continue;
            }
            if(existing != null && existing.groupID == null) {
                existing.groupID = playlist.id;
                existing.groupType = VideoDownload.GROUP_PLAYLIST;
                _downloaded.save(existing);
            }
            if(PlaylistDownloadState.needsDownload(existing != null, existing != null && isOnDisk(existing), includeMissingFiles)) {
                val ongoingDownload = getDownloading().find { it.id.value == item.id.value && it.id.value != null };
                if(ongoingDownload != null) {
                    Logger.i(TAG, "New playlist video (already downloading) ${item.name}");
                    ongoingDownload.groupID = playlist.id;
                    ongoingDownload.groupType = VideoDownload.GROUP_PLAYLIST;
                    updateDownloading(ongoingDownload);
                }
                else {
                    Logger.i(TAG, "New playlist video ${item.name}");
                    download(VideoDownload(item, playlistDownload.targetPxCount, playlistDownload.targetBitrate, true)
                        .withGroup(VideoDownload.GROUP_PLAYLIST, playlist.id), false);
                    hasNew = true;
                }
            }
            else
                Logger.i(TAG, "New playlist video (already downloaded) ${item.name}");
        }
        if(playlist.videos.isNotEmpty() && Settings.instance.downloads.shouldDownload()) {
            if(hasNew) {
                UIDialogs.toast("Downloading [${playlist.name}]")
                StateApp.withContext {
                    DownloadService.getOrCreateService(it);
                }
            }
            onDownloadsChanged.emit();
        }
    }
    fun downloadWatchLater(targetPixelCount: Long?, targetBitrate: Long?) {
        val playlistDownload = PlaylistDownloadDescriptor(VideoDownload.GROUP_WATCHLATER, targetPixelCount, targetBitrate);
        _downloadPlaylists.save(playlistDownload);
        continueDownloadWatchLater(playlistDownload, true);
    }
    fun download(playlist: Playlist, targetPixelcount: Long?, targetBitrate: Long?) {
        val playlistDownload = PlaylistDownloadDescriptor(playlist.id, targetPixelcount, targetBitrate);
        _downloadPlaylists.save(playlistDownload);
        continueDownload(playlistDownload, playlist, true);
    }
    fun download(video: IPlatformVideo, targetPixelcount: Long?, targetBitrate: Long?) {
        download(VideoDownload(video, targetPixelcount, targetBitrate));
    }
    fun download(video: IPlatformVideoDetails, videoSource: IVideoSource?, audioSource: IAudioSource?, subtitleSource: SubtitleRawSource?, videoModifier: IRequestModifier? = null, audioModifier: IRequestModifier? = null) {
        download(VideoDownload(video, videoSource, audioSource, subtitleSource, videoModifier, audioModifier));
    }

    private fun download(videoState: VideoDownload, notify: Boolean = true) {
        val shortName = if(videoState.name.length > 23)
            videoState.name.substring(0, 20) + "...";
        else
            videoState.name;

        try {
            validateDownload(videoState);
            _downloading.save(videoState);


            if(notify) {
                if(Settings.instance.downloads.shouldDownload()) {
                    UIDialogs.toast("Downloading [${shortName}]")
                    StateApp.withContext {
                        DownloadService.getOrCreateService(it);
                    }
                    onDownloadsChanged.emit();
                }
                else {
                    UIDialogs.toast("Registered [${shortName}]\n(Can't download now)");
                }
            }
        }
        catch(ex: Throwable) {
            Logger.e(TAG, "Failed to start download", ex);
            StateApp.withContext {
                UIDialogs.showDialog(
                    it,
                    R.drawable.ic_error,
                    "Failed to start download due to:\n${ex.message}", null, null,
                    0,
                    UIDialogs.Action("Ok", {}, UIDialogs.ActionStyle.PRIMARY)
                );
            }
        }
    }
    private fun validateDownload(videoState: VideoDownload) {
        if(_downloading.hasItem { it.videoEither.url == videoState.videoEither.url })
            throw IllegalStateException("Video [${videoState.name}] is already queued for download");

        //Missing or empty files do not count: a new download replaces them.
        val existing = getCachedVideo(videoState.id)?.takeIf { isOnDisk(it) };
        if(existing != null) {
            //Verify for better video
            val targetPx = if(videoState.targetPixelCount != null)
                videoState.targetPixelCount!!.toInt();
            else if(videoState.videoSource != null)
                videoState.videoSource!!.width * videoState.videoSource!!.height;
            else
                null;
            if(targetPx != null) {
                val bestExistingVideo = existing.videoSource.maxBy { it.width * it.height };
                val bestPx = bestExistingVideo.height * bestExistingVideo.width;
                if (bestPx.toFloat() / targetPx >= 0.85f)
                    throw IllegalStateException("A higher resolution video source is already downloaded");
            }

            //Verify for better bitrate
            val targetBitrate = if(videoState.targetBitrate != null)
                videoState.targetBitrate!!.toInt();
            else if(videoState.audioSource != null)
                videoState.audioSource!!.bitrate;
            else
                null;
            if(targetBitrate != null) {
                val bestExistingAudio = existing.audioSource.maxBy { it.bitrate };
                if(bestExistingAudio.bitrate / targetBitrate >= 0.85f)
                    throw IllegalStateException("A higher bitrate audio source is already downloaded");
            }
        }
    }

    suspend fun downloadSubtitles(subtitle: ISubtitleSource, contentResolver: ContentResolver): SubtitleRawSource? {
        val subtitleUri = subtitle.getSubtitlesURI();
        if(subtitleUri == null)
            return null;
        var subtitles: String? = null;
        if ("file" == subtitleUri.scheme) {
            val inputStream = contentResolver.openInputStream(subtitleUri);
            inputStream?.use { stream ->
                val reader = stream.bufferedReader();
                subtitles = reader.use { it.readText() };
            }
        } else if ("http" == subtitleUri.scheme || "https" == subtitleUri.scheme) {
            val client = ManagedHttpClient();
            val subtitleResponse = client.get(subtitleUri.toString());
            if (!subtitleResponse.isOk) {
                throw Exception("Cannot fetch subtitles from source '${subtitleUri}': ${subtitleResponse.code}");
            }

            subtitles = subtitleResponse.body?.toString()
                ?: throw Exception("Subtitles are invalid '${subtitleUri}': ${subtitleResponse.code}");
        } else {
            throw NotImplementedError("Unsuported scheme");
        }
        return if (subtitles != null) SubtitleRawSource(subtitle.name, subtitle.language, subtitle.format, subtitles!!) else null;
    }

    fun cleanupDownloads(): Pair<Int, Long> {
        val expected = getDownloadedVideos();
        val validFiles = HashSet(expected.flatMap { e ->
            e.videoSource.map { it.filePath } +
            e.audioSource.map { it.filePath } +
            e.subtitlesSources.map { it.filePath }});

        var totalDeleted: Long = 0;
        var totalDeletedCount = 0;
        _downloadsDirectory.listFiles()?.let {
            for(file in it) {
                val absUrl = file.absolutePath;
                if(!validFiles.contains(absUrl)) {
                    Logger.i("StateDownloads", "Deleting unresolved ${file.name}");
                    totalDeletedCount++;
                    totalDeleted += file.length();
                    file.delete();
                }
            }
        }

        return Pair(totalDeletedCount, totalDeleted);
    }

    fun registerPlaylistSync(context: Context, playlistId: String, targetPath: String?, exportType: ExportType) {
        if (targetPath == null) {
            if (context is IWithResultLauncher) {
                StateApp.instance.requestDirectoryAccess(context, context.getString(R.string.playlist_export_select_folder),
                    null, null, { uri ->
                        if (uri != null) registerPlaylistSync(context, playlistId, uri.toString(), exportType)
                    }, true)
            }
            return
        }
        try {
            check(isPlaylistCached(playlistId)) { "Download the playlist before enabling export sync" }
            if (getExportPlaylist(playlistId) != null) return
            val uri = Uri.parse(targetPath)
            context.contentResolver.takePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            check(DocumentFile.fromTreeUri(context, uri)?.canWrite() == true) { "Export folder is not writable" }
            _exportPlaylists.save(PlaylistExportDescriptor(playlistId, targetPath, exportType))
            syncPlaylistExport(playlistId, notify = true)
        } catch (error: Exception) {
            Logger.e(TAG, "Could not enable playlist export sync", error)
            UIDialogs.toast(context.getString(R.string.playlist_export_failed, error.message))
        }
    }

    fun resumePlaylistExports() {
        _exportPlaylists.getItems().forEach { syncPlaylistExport(it.playlistId) }
    }

    fun syncPlaylistExport(playlistId: String, notify: Boolean = false) {
        val descriptor = getExportPlaylist(playlistId) ?: return
        val context = StateApp.instance.contextOrNull?.applicationContext ?: return
        val scope = StateApp.instance.scopeOrNull ?: return
        val job = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            _exportMutex.withLock {
                if (getExportPlaylist(playlistId) !== descriptor) return@withLock
                val playlist = StatePlaylists.instance.getPlaylist(playlistId) ?: return@withLock
                var announcement: SessionAnnouncement? = null
                try {
                    var lastProgressTime = 0L
                    val videos = playlist.videos.toList()
                    val downloaded = getDownloadedVideos()
                    val failures = PlaylistExportSync(context).export(descriptor, playlist.name,
                        videos, downloaded,
                        isRegistered = { getExportPlaylist(playlistId) === descriptor },
                        save = {
                            // Removing sync must not let an in-flight export recreate its registration.
                            _exportPlaylists.save(descriptor, onlyExisting = true)
                        },
                        onProgress = { progress ->
                            val now = System.currentTimeMillis()
                            if (announcement != null && (now - lastProgressTime >= 100 || progress == 1.0)) {
                                lastProgressTime = now
                                scope.launch(Dispatchers.Main) {
                                    if (getExportPlaylist(playlistId) === descriptor)
                                        announcement?.let { it.setProgress(maxOf(it.progress ?: 0.0, progress)) }
                                }
                            }
                        },
                        onExportStarted = {
                            announcement = SessionAnnouncement(UUID.randomUUID().toString(),
                                context.getString(R.string.playlist_export_in_progress), playlist.name,
                                AnnouncementType.ONGOING, category = "download").apply { setProgress(0.0) }
                            withContext(Dispatchers.Main) {
                                StateAnnouncement.instance.registerAnnouncementSession(announcement!!)
                            }
                        })
                    if (failures > 0) throw IllegalStateException("$failures file(s) could not be exported")
                    val complete = videos.all { video -> downloaded.any { PlaylistExportSync.matchesDownload(video, it) } }
                    synchronized(_exportJobs) {
                        if (getExportPlaylist(playlistId) === descriptor)
                            _exportStates[playlistId] = if (complete) PlaylistExportState.SYNCED else PlaylistExportState.PENDING
                    }
                    withContext(Dispatchers.Main) {
                        StateAnnouncement.instance.deleteAnnouncement("playlist-export-$playlistId")
                        if (notify && complete) UIDialogs.toast(context.getString(R.string.playlist_export_finished))
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Logger.e(TAG, "Playlist export sync failed", error)
                    synchronized(_exportJobs) {
                        if (getExportPlaylist(playlistId) === descriptor)
                            _exportStates[playlistId] = PlaylistExportState.FAILED
                    }
                    withContext(Dispatchers.Main) {
                        if (getExportPlaylist(playlistId) === descriptor) {
                            StateAnnouncement.instance.registerAnnouncement("playlist-export-$playlistId",
                                context.getString(R.string.playlist_export_sync),
                                context.getString(R.string.playlist_export_failed, error.message),
                                AnnouncementType.SESSION)
                            if (notify) UIDialogs.toast(context.getString(R.string.playlist_export_failed, error.message))
                        }
                    }
                } finally {
                    withContext(NonCancellable + Dispatchers.Main) {
                        announcement?.let { StateAnnouncement.instance.deleteAnnouncement(it.id) }
                    }
                }
            }
        }
        synchronized(_exportJobs) {
            if (getExportPlaylist(playlistId) !== descriptor) {
                job.cancel()
                return
            }
            _exportStates[playlistId] = PlaylistExportState.PENDING
            _exportJobs.getOrPut(playlistId) { mutableSetOf() }.add(job)
        }
        job.invokeOnCompletion {
            synchronized(_exportJobs) {
                _exportJobs[playlistId]?.let { jobs ->
                    jobs.remove(job)
                    if (jobs.isEmpty()) _exportJobs.remove(playlistId)
                }
            }
            onDownloadsChanged.emit()
        }
        onDownloadsChanged.emit()
        job.start()
    }

    enum class PlaylistExportState {
        PENDING, EXPORTING, SYNCED, FAILED
    }

    fun getDownloadsDirectory(): File{
        return _downloadsDirectory;
    }

    fun exportPlaylist(context: Context, playlistId: String) {
        if(context is IWithResultLauncher)
            StateApp.instance.requestDirectoryAccess(context, "Export Playlist", "To export playlist to directory", null) {
                if (it == null)
                    return@requestDirectoryAccess;

                val root = DocumentFile.fromTreeUri(context, it!!);

                val playlist = StatePlaylists.instance.getPlaylist(playlistId);
                var localVideos = StateDownloads.instance.getDownloadedVideosPlaylist(playlistId);
                if(playlist != null) {
                    val missing = playlist.videos
                        .filter { vid -> !localVideos.any { it.id.value == null || it.id.value == vid.id.value  } }
                        .map { getCachedVideo(it.id) }
                        .filterNotNull();
                    if(missing.size > 0)
                        localVideos = localVideos + missing;
                };

                var lastNotifyTime = -1L;

                UIDialogs.showDialogProgress(context) {
                    StateApp.instance.scopeOrNull?.launch(Dispatchers.IO) {
                        it.setText("Exporting videos..");
                        var i = 0;
                        var success = 0;
                        for (video in localVideos) {
                            withContext(Dispatchers.Main) {
                                it.setText("Exporting videos...(${i}/${localVideos.size})");
                            }

                            try {
                                val export = VideoExport(video, video.videoSource.firstOrNull(), video.audioSource.firstOrNull(), video.subtitlesSources.firstOrNull());
                                Logger.i(TAG, "Exporting [${export.videoLocal.name}] started");

                                val file = export.export(context, { progress ->
                                    val now = System.currentTimeMillis();
                                    if (lastNotifyTime == -1L || now - lastNotifyTime > 100) {
                                        it.setProgress(progress);
                                        lastNotifyTime = now;
                                    }
                                }, root);
                                success++;
                            } catch(ex: Throwable) {
                                Logger.e(TAG, "Failed export [${video.name}]: ${ex.message}", ex);
                            }
                            i++;
                        }
                        withContext(Dispatchers.Main) {
                            it.setProgress(1f);
                            it.dismiss();
                            UIDialogs.appToast("Finished exporting playlist (${success} videos${if(i < success) ", ${i} errors" else ""})");
                        }
                    };
                }
            }
    }

    fun export(context: Context, videoLocal: VideoLocal, videoSource: LocalVideoSource?, audioSource: LocalAudioSource?, subtitleSource: LocalSubtitleSource?) {
        var lastNotifyTime = -1L;

        UIDialogs.showDialogProgress(context) {
            it.setText("Exporting content..");
            it.setProgress(0f);
            StateApp.instance.scopeOrNull?.launch(Dispatchers.IO) {
                val export = VideoExport(videoLocal, videoSource, audioSource, subtitleSource);
                try {
                    Logger.i(TAG, "Exporting [${export.videoLocal.name}] started");

                    val file = export.export(context, { progress ->
                        val now = System.currentTimeMillis();
                        if (lastNotifyTime == -1L || now - lastNotifyTime > 100) {
                            StateApp.instance.scopeOrNull?.launch(Dispatchers.Main) {
                                it.setProgress(progress);
                            }
                            lastNotifyTime = now;
                        }
                    }, null);

                    withContext(Dispatchers.Main) {
                        it.setProgress(100.0f)
                        it.dismiss()

                        StateAnnouncement.instance.registerAnnouncement(UUID.randomUUID().toString(), "File exported", "Exported [${file.uri}]", AnnouncementType.SESSION, time = null, category = "download", actionButton = "Open") {
                            file.share(context);
                        };
                    }
                } catch(ex: Throwable) {
                    Logger.e(TAG, "Failed export [${export.videoLocal.name}]: ${ex.message}", ex);

                }
            }
        }
    }

    companion object {
        const val TAG = "StateDownloads";

        private var _instance : StateDownloads? = null;
        val instance : StateDownloads
            get(){
            if(_instance == null)
                _instance = StateDownloads();
            return _instance!!;
        };

        fun finish() {
            _instance?.let {
                _instance = null;
            }
        }
    }
}