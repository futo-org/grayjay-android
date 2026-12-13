package com.futo.platformplayer.fragment.mainactivity.main

import android.content.Context
import android.graphics.drawable.Animatable
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.core.view.setPadding
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy
import com.futo.platformplayer.R
import com.futo.platformplayer.Settings
import com.futo.platformplayer.UIDialogs
import com.futo.platformplayer.UISlideOverlays
import com.futo.platformplayer.api.media.models.video.IPlatformVideo
import com.futo.platformplayer.assume
import com.futo.platformplayer.downloads.PlaylistDownloadState
import com.futo.platformplayer.downloads.VideoDownload
import com.futo.platformplayer.images.GlideHelper
import com.futo.platformplayer.images.GlideHelper.Companion.crossfade
import com.futo.platformplayer.states.StateDownloads
import com.futo.platformplayer.states.StatePlaylists
import com.futo.platformplayer.toHumanDuration
import com.futo.platformplayer.toHumanTime
import com.futo.platformplayer.views.SearchView
import com.futo.platformplayer.views.lists.VideoListEditorView
import com.futo.platformplayer.withMaxSizePx

abstract class VideoListEditorView : LinearLayout {
    private var _videoListEditorView: VideoListEditorView;
    private var _imagePlaylistThumbnail: ImageView;
    private var _textName: TextView;
    private var _textMetadata: TextView;
    private var _loaderOverlay: FrameLayout;
    private var _imageLoader: ImageView;
    private val _downloadButtonContainer: FrameLayout;
    private val _downloadCompleteBadge: ImageView;
    private val _syncButtonContainer: FrameLayout;
    private val _syncEnabledBadge: ImageView;
    protected var overlayContainer: FrameLayout
        private set;
    protected var _buttonDownload: ImageButton;
    protected var _buttonExport: ImageButton;
    protected var _buttonSync: ImageButton;
    private var _buttonShare: ImageButton;
    private var _buttonEdit: ImageButton;
    private var _buttonSearch: ImageButton;

    private var _search: SearchView;

    private var _onShare: (()->Unit)? = null;

    private var _metadataText: String = "";
    /** Per-video download count, for example "3/5 downloaded". */
    private var _downloadSummary: String? = null;

    private var _loadedVideos: List<IPlatformVideo>? = null;
    private var _loadedVideosCanEdit: Boolean = false;

    fun hideSearchKeyboard() {
        (context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(_search.textSearch.windowToken, 0)
        _search.textSearch.clearFocus();
    }

    constructor(inflater: LayoutInflater) : super(inflater.context) {
        inflater.inflate(R.layout.fragment_video_list_editor, this);

        val videoListEditorView = findViewById<VideoListEditorView>(R.id.video_list_editor);
        _textName = findViewById(R.id.text_name);
        _textMetadata = findViewById(R.id.text_metadata);
        _imagePlaylistThumbnail = findViewById(R.id.image_playlist_thumbnail);
        _loaderOverlay = findViewById(R.id.layout_loading_overlay);
        _imageLoader = findViewById(R.id.image_loader);
        overlayContainer = findViewById(R.id.overlay_container);
        val buttonPlayAll = findViewById<LinearLayout>(R.id.button_play_all);
        val buttonShuffle = findViewById<LinearLayout>(R.id.button_shuffle);
        _buttonEdit = findViewById(R.id.button_edit);
        _downloadButtonContainer = findViewById(R.id.download_button_container);
        _downloadCompleteBadge = findViewById(R.id.download_complete_badge);
        _buttonDownload = findViewById(R.id.button_download);
        setButtonDownloadVisible(false);
        _buttonExport = findViewById(R.id.button_export);
        _buttonExport.visibility = View.GONE;
        _syncButtonContainer = findViewById(R.id.sync_button_container);
        _syncEnabledBadge = findViewById(R.id.sync_enabled_badge);
        _buttonSync = findViewById(R.id.button_sync)
        setButtonSyncVisible(false);
        _buttonSearch = findViewById(R.id.button_search);

        _search = findViewById(R.id.search_bar);
        _search.visibility = View.GONE;
        _search.onSearchChanged.subscribe {
            updateVideoFilters();
        }

        _buttonSearch.setOnClickListener {
            if(_search.isVisible) {
                _search.visibility = View.GONE;
                _search.textSearch.text = "";
                updateVideoFilters();
                _buttonSearch.setImageResource(R.drawable.ic_search);
                hideSearchKeyboard();
            }
            else {
                _search.visibility = View.VISIBLE;
                _buttonSearch.setImageResource(R.drawable.ic_search_off);
            }
        }

        _buttonShare = findViewById(R.id.button_share);
        val onShare = _onShare;
        if(onShare != null) {
            _buttonShare.setOnClickListener {  hideSearchKeyboard(); onShare.invoke() };
            _buttonShare.visibility = View.VISIBLE;
        }
        else
            _buttonShare.visibility = View.GONE;

        buttonPlayAll.setOnClickListener { hideSearchKeyboard();onPlayAllClick(); hideSearchKeyboard(); };
        buttonShuffle.setOnClickListener { hideSearchKeyboard();onShuffleClick(); hideSearchKeyboard(); };

        _buttonEdit.setOnClickListener {  hideSearchKeyboard(); onEditClick(); };
        setButtonExportVisible(false);
        setButtonSyncVisible(false);
        setButtonDownloadVisible(canEdit());

        videoListEditorView.onVideoOrderChanged.subscribe(::onVideoOrderChanged);
        videoListEditorView.onVideoRemoved.subscribe(::onVideoRemoved);
        videoListEditorView.onVideoOptions.subscribe(::onVideoOptions);
        videoListEditorView.onVideoClicked.subscribe { hideSearchKeyboard(); onVideoClicked(it)};

        _videoListEditorView = videoListEditorView;
    }

    fun setOnShare(onShare: (()-> Unit)? = null) {
        _onShare = onShare;
        _buttonShare.setOnClickListener {
            hideSearchKeyboard();
            onShare?.invoke();
        };
        _buttonShare.visibility = View.VISIBLE;
    }

    open fun canEdit(): Boolean { return false; }
    open fun onPlayAllClick() { }
    open fun onShuffleClick() { }
    open fun onEditClick() { }
    open fun onVideoRemoved(video: IPlatformVideo) {}
    open fun onVideoOptions(video: IPlatformVideo) {}
    open fun onVideoOrderChanged(videos : List<IPlatformVideo>) {}
    open fun onVideoClicked(video: IPlatformVideo) {

    }

    protected fun updateDownloadState(groupType: String, playlistId: String, onDownload: ()->Unit) {
        val state = StateDownloads.instance.getPlaylistDownloadState(groupType, playlistId);
        val dp10 = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 10f, resources.displayMetrics);

        _downloadSummary = state.summary;
        renderMetadata();

        val isPlaylistCached = StateDownloads.instance.isPlaylistCached(playlistId);
        val canSync = groupType == VideoDownload.GROUP_PLAYLIST && isPlaylistCached;

        _buttonDownload.setBackgroundResource(if (state.kind == PlaylistDownloadState.Kind.PARTIAL) R.drawable.background_button_round_partial else R.drawable.background_button_round);
        _downloadCompleteBadge.isVisible = state.kind == PlaylistDownloadState.Kind.COMPLETE;

        val isSynced = StateDownloads.instance.getExportPlaylist(playlistId) != null;
        val exportState = StateDownloads.instance.getPlaylistExportState(playlistId);
        val isExporting = isSynced && exportState == StateDownloads.PlaylistExportState.EXPORTING;
        (_syncEnabledBadge.drawable as? Animatable)?.stop();
        _syncEnabledBadge.setImageResource(if (isExporting) R.drawable.ic_loader_animated else R.drawable.ic_check);
        _syncEnabledBadge.isVisible = isSynced && (isExporting || exportState == StateDownloads.PlaylistExportState.SYNCED);
        if (isExporting) (_syncEnabledBadge.drawable as? Animatable)?.start();
        _buttonSync.contentDescription = context.getString(when {
            isExporting -> R.string.playlist_export_in_progress
            isSynced -> R.string.playlist_export_sync_enabled
            else -> R.string.playlist_export_sync
        });
        _buttonSync.setPadding(dp10.toInt());

        when (state.kind) {
            PlaylistDownloadState.Kind.DOWNLOADING -> {
                _buttonDownload.contentDescription = context.getString(R.string.playlist_download_cancel);
                setButtonExportVisible(false);
                setButtonSyncVisible(canSync);
                _buttonDownload.setImageResource(R.drawable.ic_loader_animated);
                _buttonDownload.drawable.assume<Animatable, Unit> { it.start() };
                _buttonDownload.setOnClickListener { hideSearchKeyboard();
                    //Same choices as a partial playlist: "Download missing" also starts queued videos that stopped on an error.
                    if (StateDownloads.instance.getPlaylistDownload(playlistId) != null)
                        showDownloadMissingDialog(groupType, playlistId, onDownload);
                    else
                        UIDialogs.showConfirmationDialog(context, context.getString(R.string.are_you_sure_you_want_to_delete_the_downloaded_videos), {
                            StateDownloads.instance.deleteCachedPlaylist(playlistId);
                            updateDownloadState(groupType, playlistId, onDownload);
                        });
                }
            }
            PlaylistDownloadState.Kind.COMPLETE -> {
                setButtonExportVisible(true)
                setButtonSyncVisible(canSync);
                _buttonDownload.setImageResource(R.drawable.ic_download);
                _buttonDownload.contentDescription = context.getString(R.string.playlist_download_remove);
                _buttonDownload.setOnClickListener { hideSearchKeyboard();
                    UIDialogs.showConfirmationDialog(context, context.getString(R.string.are_you_sure_you_want_to_delete_the_downloaded_videos), {
                        StateDownloads.instance.deleteCachedPlaylist(playlistId);
                        updateDownloadState(groupType, playlistId, onDownload);
                    });
                }
            }
            PlaylistDownloadState.Kind.PARTIAL -> {
                setButtonExportVisible(state.downloadedCount > 0);
                setButtonSyncVisible(canSync);
                _buttonDownload.setImageResource(R.drawable.ic_download);
                _buttonDownload.contentDescription = context.getString(R.string.download_missing);
                _buttonDownload.setOnClickListener { hideSearchKeyboard();
                    if (StateDownloads.instance.getPlaylistDownload(playlistId) == null)
                        onDownload(); //Videos downloaded one by one: ask the quality once, then only the missing videos download.
                    else
                        showDownloadMissingDialog(groupType, playlistId, onDownload);
                }
            }
            PlaylistDownloadState.Kind.NONE -> {
                setButtonExportVisible(false);
                setButtonSyncVisible(false);
                _buttonDownload.setImageResource(R.drawable.ic_download);
                _buttonDownload.contentDescription = context.getString(R.string.cd_button_download);
                _buttonDownload.setOnClickListener { hideSearchKeyboard();
                    onDownload();
                }
            }
        }
        _buttonDownload.setPadding(dp10.toInt());
    }

    private fun showDownloadMissingDialog(groupType: String, playlistId: String, onDownload: ()->Unit) {
        val state = StateDownloads.instance.getPlaylistDownloadState(groupType, playlistId);
        val missing = state.missing.size;
        UIDialogs.showDialog(context, R.drawable.ic_download,
            context.getString(R.string.playlist_downloaded_count, state.downloadedCount, state.total),
            context.resources.getQuantityString(R.plurals.playlist_missing_videos, missing, missing), null, 0,
            UIDialogs.Action(context.getString(R.string.delete_downloads), {
                UIDialogs.showConfirmationDialog(context, context.getString(R.string.are_you_sure_you_want_to_delete_the_downloaded_videos), {
                    StateDownloads.instance.deleteCachedPlaylist(playlistId);
                    updateDownloadState(groupType, playlistId, onDownload);
                });
            }, UIDialogs.ActionStyle.DANGEROUS),
            UIDialogs.Action(context.getString(R.string.cancel), {}, UIDialogs.ActionStyle.NONE),
            UIDialogs.Action(context.getString(R.string.download_missing), {
                StateDownloads.instance.downloadMissing(groupType, playlistId);
                if (!Settings.instance.downloads.shouldDownload())
                    UIDialogs.toast(context.getString(R.string.download_missing_registered));
            }, UIDialogs.ActionStyle.PRIMARY)
        );
    }

    protected fun setName(name: String?) {
        _textName.text = name ?: "";
    }

    protected fun setMetadata(videoCount: Int = -1, duration: Long = -1) {
        val parts = mutableListOf<String>()
        if(videoCount >= 0)
            parts.add("${videoCount} " + context.getString(R.string.videos));
        if(duration > 0)
            parts.add("${duration.toHumanDuration(false)} ");

        _metadataText = parts.joinToString(" • ");
        _downloadSummary = null; //updateDownloadState sets it again for a playlist that can download.
        renderMetadata();
    }

    private fun renderMetadata() {
        _textMetadata.text = listOfNotNull(_metadataText.takeIf { it.isNotBlank() }?.trim(), _downloadSummary).joinToString(" • ");
    }

    protected fun setVideos(videos: List<IPlatformVideo>?, canEdit: Boolean, thumbnail: String? = null) {
        if(thumbnail != null) {
            _imagePlaylistThumbnail.let {
                Glide.with(it)
                    .load(thumbnail)
                    .placeholder(R.drawable.placeholder_video_thumbnail)
                    .crossfade()
                    .into(it);
            }
        }
        else {
            if (videos != null && videos.isNotEmpty()) {
                val video = videos.first();
                _imagePlaylistThumbnail.let {
                    Glide.with(it)
                        .load(video.thumbnails.getHQThumbnail())
                        .withMaxSizePx()
                        .placeholder(R.drawable.placeholder_video_thumbnail)
                        .crossfade()
                        .into(it);
                };
            } else {
                Glide.with(_imagePlaylistThumbnail)
                    .load(R.drawable.placeholder_video_thumbnail)
                    .into(_imagePlaylistThumbnail)
            }
        }
        if(videos == null || videos.isEmpty())
            _textMetadata.text = "0 " + context.getString(R.string.videos);

        _loadedVideos = videos;
        _loadedVideosCanEdit = canEdit;
        _videoListEditorView.setVideos(videos, canEdit);
    }
    fun filterVideos(videos: List<IPlatformVideo>): List<IPlatformVideo> {
        var toReturn = videos;
        val searchStr = _search.textSearch.text
        if(!searchStr.isNullOrBlank())
            toReturn = toReturn.filter { it.name.contains(searchStr, true) || it.author.name.contains(searchStr, true) };
        return toReturn;
    }

    fun updateVideoFilters() {
        val videos = _loadedVideos ?: return;
        val filteredVideos = filterVideos(videos)
        _videoListEditorView.setVideos(filteredVideos, _loadedVideosCanEdit && filteredVideos.size == videos.size);
    }

    protected fun setButtonDownloadVisible(isVisible: Boolean) {
        _downloadButtonContainer.isVisible = isVisible;
        _buttonDownload.visibility = if (isVisible) View.VISIBLE else View.GONE;
    }
    protected fun setButtonExportVisible(isVisible: Boolean) {
        _buttonExport.visibility = if (isVisible) View.VISIBLE else View.GONE;
    }
    protected fun setButtonSyncVisible(isVisible: Boolean) {
        _syncButtonContainer.isVisible = isVisible;
        _buttonSync.visibility = if (isVisible) View.VISIBLE else View.GONE;
    }

    protected fun setButtonEditVisible(isVisible: Boolean) {
        _buttonEdit.visibility = if (isVisible) View.VISIBLE else View.GONE;
    }

    protected fun setLoading(isLoading: Boolean) {
        if(isLoading){
            (_imageLoader.drawable as Animatable?)?.start()
            _loaderOverlay.visibility = View.VISIBLE;
        }
        else {
            _loaderOverlay.visibility = View.GONE;
            (_imageLoader.drawable as Animatable?)?.stop()
        }
    }
}
