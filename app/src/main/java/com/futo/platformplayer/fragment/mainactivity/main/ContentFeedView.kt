package com.futo.platformplayer.fragment.mainactivity.main

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.Log
import android.view.LayoutInflater
import android.widget.LinearLayout
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import com.google.android.material.snackbar.Snackbar
import androidx.recyclerview.widget.RecyclerView
import com.futo.platformplayer.R
import com.futo.platformplayer.Settings
import com.futo.platformplayer.UIDialogs
import com.futo.platformplayer.UISlideOverlays
import com.futo.platformplayer.api.media.models.article.IPlatformArticle
import com.futo.platformplayer.api.media.models.contents.ContentType
import com.futo.platformplayer.api.media.models.contents.IPlatformContent
import com.futo.platformplayer.api.media.models.playlists.IPlatformPlaylist
import com.futo.platformplayer.api.media.models.post.IPlatformPost
import com.futo.platformplayer.api.media.models.video.IPlatformVideo
import com.futo.platformplayer.api.media.models.video.SerializedPlatformVideo
import com.futo.platformplayer.api.media.platforms.js.models.JSWeb
import com.futo.platformplayer.api.media.structures.IPager
import com.futo.platformplayer.fragment.mainactivity.main.ShortView.Companion
import com.futo.platformplayer.logging.Logger
import com.futo.platformplayer.states.StateHistory
import com.futo.platformplayer.states.StateMeta
import com.futo.platformplayer.states.StatePlayer
import com.futo.platformplayer.states.StatePlaylists
import com.futo.platformplayer.video.PlayerManager
import com.futo.platformplayer.views.FeedStyle
import com.futo.platformplayer.views.adapters.ContentPreviewViewHolder
import com.futo.platformplayer.views.adapters.InsertedViewAdapterWithLoader
import com.futo.platformplayer.views.adapters.InsertedViewHolder
import com.futo.platformplayer.views.adapters.feedtypes.PreviewContentListAdapter
import com.futo.platformplayer.views.adapters.feedtypes.PreviewNestedVideoViewHolder
import com.futo.platformplayer.views.adapters.feedtypes.PreviewVideoViewHolder
import com.futo.platformplayer.views.overlays.slideup.SlideUpMenuItem
import com.futo.platformplayer.views.overlays.slideup.SlideUpMenuOverlay
import com.futo.platformplayer.withTimestamp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.floor
import kotlin.math.max

abstract class ContentFeedView<TFragment> : FeedView<TFragment, IPlatformContent, IPlatformContent, IPager<IPlatformContent>, ContentPreviewViewHolder> where TFragment : MainFragment {
    private var _exoPlayer: PlayerManager? = null;

    override val feedStyle: FeedStyle = FeedStyle.PREVIEW;

    private var _previewsEnabled: Boolean = true;
    override val visibleThreshold: Int get() = if (feedStyle == FeedStyle.PREVIEW) { 5 } else { 10 };
    protected lateinit var headerView: LinearLayout;
    private var _videoOptionsOverlay: SlideUpMenuOverlay? = null;
    protected open val shouldShowTimeBar: Boolean get() = true

    constructor(fragment: TFragment, inflater: LayoutInflater, cachedRecyclerData: RecyclerData<InsertedViewAdapterWithLoader<ContentPreviewViewHolder>, GridLayoutManager, IPager<IPlatformContent>, IPlatformContent, IPlatformContent, InsertedViewHolder<ContentPreviewViewHolder>>? = null) : super(fragment, inflater, cachedRecyclerData) {
        ItemTouchHelper(SwipeCallback()).attachToRecyclerView(_recyclerResults);
    }

    // Optional (Settings > Browsing): swipe a video left to mark it watched, or right
    // to save it to Watch Later. A bar with an Undo button follows each swipe.
    private inner class SwipeCallback : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {
        private val _paintBackground = Paint();
        private val _paintText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE;
            textSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 22f, resources.displayMetrics);
            typeface = Typeface.DEFAULT_BOLD;
        };

        private fun videoOf(viewHolder: RecyclerView.ViewHolder): IPlatformVideo? {
            val child = (viewHolder as? InsertedViewHolder<*>)?.childViewHolder as? PreviewVideoViewHolder ?: return null;
            return child.currentVideo;
        }

        override fun getSwipeDirs(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder): Int {
            if (!Settings.instance.browsing.feedSwipeActions || videoOf(viewHolder) == null)
                return 0;
            return super.getSwipeDirs(recyclerView, viewHolder);
        }

        override fun onMove(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean = false;

        override fun getSwipeThreshold(viewHolder: RecyclerView.ViewHolder): Float = 0.35f;

        override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
            val video = videoOf(viewHolder);
            val index = if (video != null) recyclerData.results.indexOf(video) else -1;
            if (video == null || index < 0) {
                recyclerData.adapter.notifyItemChanged(viewHolder.bindingAdapterPosition);
                return;
            }

            if (direction == ItemTouchHelper.LEFT) {
                val previousPosition = StateHistory.instance.getHistoryPosition(video.url);
                StateHistory.instance.markAsWatched(video);
                recyclerData.results.removeAt(index);
                recyclerData.adapter.notifyItemRemoved(recyclerData.adapter.childToParentPosition(index));
                showUndo(context.getString(R.string.marked_as_watched)) {
                    // Put the watched progress back as it was, and the card back where it was.
                    if (previousPosition <= 0) {
                        StateHistory.instance.removeHistory(video.url);
                    } else {
                        StateHistory.instance.getHistoryByVideo(video, true)?.let {
                            StateHistory.instance.updateHistoryPosition(video, it, true, previousPosition);
                        };
                    }
                    val restoreAt = index.coerceAtMost(recyclerData.results.size);
                    recyclerData.results.add(restoreAt, video);
                    recyclerData.adapter.notifyItemInserted(recyclerData.adapter.childToParentPosition(restoreAt));
                };
            } else {
                // Saving keeps the video in the feed: put the card back.
                recyclerData.adapter.notifyItemChanged(recyclerData.adapter.childToParentPosition(index));
                if (StatePlaylists.instance.addToWatchLater(SerializedPlatformVideo.fromVideo(video), true)) {
                    showUndo(context.getString(R.string.added_to_watch_later)) {
                        StatePlaylists.instance.removeFromWatchLater(video.url, true);
                    };
                } else {
                    UIDialogs.toast(context.getString(R.string.already_in_watch_later));
                }
            }
        }

        // A bar at the bottom with a big UNDO button, for a swipe made by mistake.
        private fun showUndo(message: String, undo: () -> Unit) {
            val bar = Snackbar.make(this@ContentFeedView, message, UNDO_DURATION_MS)
                .setAction(context.getString(R.string.undo)) { undo() };
            bar.view.findViewById<android.widget.TextView>(com.google.android.material.R.id.snackbar_text)?.textSize = 18f;
            bar.view.findViewById<android.widget.TextView>(com.google.android.material.R.id.snackbar_action)?.textSize = 20f;
            bar.show();
        }

        override fun onChildDraw(c: Canvas, recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder, dX: Float, dY: Float, actionState: Int, isCurrentlyActive: Boolean) {
            if (actionState == ItemTouchHelper.ACTION_STATE_SWIPE && dX != 0f) {
                val item = viewHolder.itemView;
                val pad = 24f * resources.displayMetrics.density;
                val textY = item.top + item.height / 2f - (_paintText.descent() + _paintText.ascent()) / 2f;
                if (dX > 0) {
                    _paintBackground.color = Color.rgb(0x1E, 0x88, 0xE5);
                    c.drawRect(item.left.toFloat(), item.top.toFloat(), item.left + dX, item.bottom.toFloat(), _paintBackground);
                    _paintText.textAlign = Paint.Align.LEFT;
                    c.drawText(context.getString(R.string.watch_later), item.left + pad, textY, _paintText);
                } else {
                    _paintBackground.color = Color.rgb(0x43, 0xA0, 0x47);
                    c.drawRect(item.right + dX, item.top.toFloat(), item.right.toFloat(), item.bottom.toFloat(), _paintBackground);
                    _paintText.textAlign = Paint.Align.RIGHT;
                    c.drawText(context.getString(R.string.watched), item.right - pad, textY, _paintText);
                }
            }
            super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive);
        }
    }

    override fun filterResults(results: List<IPlatformContent>): List<IPlatformContent> {
        return results;
    }

    override fun createAdapter(recyclerResults: RecyclerView, context: Context, dataset: ArrayList<IPlatformContent>): InsertedViewAdapterWithLoader<ContentPreviewViewHolder> {
        val player = StatePlayer.instance.getThumbnailPlayerOrCreate(context);
        player.modifyState("ThumbnailPlayer") { state -> state.muted = true };
        _exoPlayer = player;

        return PreviewContentListAdapter(fragment.lifecycleScope, context, feedStyle ?: FeedStyle.THUMBNAIL, dataset, player, _previewsEnabled, arrayListOf(), arrayListOf(), shouldShowTimeBar).apply {
            attachAdapterEvents(this);
        }
    }

    private fun attachAdapterEvents(adapter: PreviewContentListAdapter) {
        adapter.onContentUrlClicked.subscribe(this, this@ContentFeedView::onContentUrlClicked);
        adapter.onUrlClicked.subscribe(this, this@ContentFeedView::onUrlClicked);
        adapter.onContentClicked.subscribe(this) { content, time ->
            this@ContentFeedView.onContentClicked(content, time);
        };
        adapter.onChannelClicked.subscribe(this) { fragment.navigate<ChannelFragment>(it) };
        adapter.onAddToClicked.subscribe(this) { content ->
            //TODO: Reconstruct search video from detail if search is null
            if(content is IPlatformVideo) {
                showVideoOptionsOverlay(content)
            }
        };
        adapter.onAddToQueueClicked.subscribe(this) {
            if(it is IPlatformVideo) {
                StatePlayer.instance.addToQueue(it);
            }
        };
        adapter.onAddToWatchLaterClicked.subscribe(this) {
            if(it is IPlatformVideo) {
                if(StatePlaylists.instance.addToWatchLater(SerializedPlatformVideo.fromVideo(it), true))
                    UIDialogs.toast("Added to watch later\n[${it.name}]");
                else
                    UIDialogs.toast(context.getString(R.string.already_in_watch_later))
            }
        };
        adapter.onLongPress.subscribe(this) {
            if (it is IPlatformVideo) {
                showVideoOptionsOverlay(it)
            }
        };
    }

    fun onBackPressed(): Boolean {
        val videoOptionsOverlay = _videoOptionsOverlay
        if (videoOptionsOverlay != null) {
            if (videoOptionsOverlay.isVisible) {
                videoOptionsOverlay.hide();
                _videoOptionsOverlay = null
                return true;
            }

            _videoOptionsOverlay = null
            return false
        }

        return false
    }

    private fun showVideoOptionsOverlay(content: IPlatformVideo) {
        _overlayContainer.let {
            _videoOptionsOverlay = UISlideOverlays.showVideoOptionsOverlay(content, it, SlideUpMenuItem(
                context,
                R.drawable.ic_visibility_off,
                context.getString(R.string.hide),
                context.getString(R.string.hide_from_home),
                tag = "hide",
                call = { StateMeta.instance.addHiddenVideo(content.url);
                    if (fragment is HomeFragment) {
                        val removeIndex = recyclerData.results.indexOf(content);
                        if (removeIndex >= 0) {
                            recyclerData.results.removeAt(removeIndex);
                            recyclerData.adapter.notifyItemRemoved(recyclerData.adapter.childToParentPosition(removeIndex));
                        }
                    }
                }),
                SlideUpMenuItem(context,
                    R.drawable.ic_playlist,
                    context.getString(R.string.play_feed_as_queue),
                    context.getString(R.string.play_entire_feed),
                    tag = "playFeed",
                    call = {
                        val newQueue = listOf(content) + recyclerData.results
                            .filterIsInstance<IPlatformVideo>()
                            .filter { it != content };
                        StatePlayer.instance.setQueue(newQueue, StatePlayer.TYPE_QUEUE, "Feed Queue",
                            focus = true,
                            shuffle = false
                        );
                    })
            );
        }
    }

    private fun detachAdapterEvents() {
        val adapter = recyclerData.adapter as PreviewContentListAdapter? ?: return;
        adapter.onContentUrlClicked.remove(this);
        adapter.onUrlClicked.remove(this);
        adapter.onContentClicked.remove(this);
        adapter.onChannelClicked.remove(this);
        adapter.onAddToClicked.remove(this);
        adapter.onAddToQueueClicked.remove(this);
        adapter.onAddToWatchLaterClicked.remove(this);
        adapter.onLongPress.remove(this);
    }

    override fun onRestoreCachedData(cachedData: RecyclerData<InsertedViewAdapterWithLoader<ContentPreviewViewHolder>, GridLayoutManager, IPager<IPlatformContent>, IPlatformContent, IPlatformContent, InsertedViewHolder<ContentPreviewViewHolder>>) {
        super.onRestoreCachedData(cachedData)

        (cachedData.adapter as PreviewContentListAdapter?)?.let { attachAdapterEvents(it) };
    }

    override fun createLayoutManager(
        recyclerResults: RecyclerView,
        context: Context
    ): GridLayoutManager {
        val glmResults =
            GridLayoutManager(
                context,
                max((resources.configuration.screenWidthDp.toDouble() / resources.getInteger(R.integer.column_width_dp)).toInt(), 1)
            );
        return glmResults
    }

    override fun onScrollStateChanged(newState: Int) {
        if (!_previewsEnabled)
            return;

        if (newState == RecyclerView.SCROLL_STATE_IDLE)
            playPreview();
    }

    protected open fun onContentClicked(content: IPlatformContent, time: Long) {
        if(content is IPlatformVideo) {
            if (StatePlayer.instance.hasQueue) {
                StatePlayer.instance.insertToQueue(content, true);
            } else {
                if (Settings.instance.playback.shouldResumePreview(time))
                    fragment.navigate<VideoDetailFragment>(content.withTimestamp(time)).maximizeVideoDetail();
                else
                    fragment.navigate<VideoDetailFragment>(content).maximizeVideoDetail();
            }
        } else if (content is IPlatformPlaylist) {
            fragment.navigate<RemotePlaylistFragment>(content);
        } else if (content is IPlatformPost) {
            fragment.navigate<PostDetailFragment>(content);
        } else if(content is IPlatformArticle) {
            fragment.navigate<ArticleDetailFragment>(content);
        }
        else if(content is JSWeb) {
            fragment.navigate<WebDetailFragment>(content);
        }
        else
            UIDialogs.appToast("Unknown content type [" + content.contentType.name + "]");
    }
    protected open fun onContentUrlClicked(url: String, contentType: ContentType) {
        when(contentType) {
            ContentType.MEDIA -> {
                StatePlayer.instance.clearQueue()
                fragment.navigate<VideoDetailFragment>(url).maximizeVideoDetail()
            }
            ContentType.PLAYLIST -> fragment.navigate<RemotePlaylistFragment>(url)
            ContentType.URL -> fragment.navigate<BrowserFragment>(url)
            ContentType.CHANNEL -> fragment.navigate<ChannelFragment>(url)
            else -> {};
        }
    }
    protected open fun onUrlClicked(url: String) {
        fragment.navigate<BrowserFragment>(url);
    }

    private fun playPreview() {
        if(feedStyle == FeedStyle.THUMBNAIL || recyclerData.layoutManager.spanCount > 1)
            return;

        val firstVisible = recyclerData.layoutManager.findFirstVisibleItemPosition()
        val lastVisible = recyclerData.layoutManager.findLastVisibleItemPosition()
        val itemsVisible = lastVisible - firstVisible + 1;
        val autoPlayIndex = (firstVisible + floor(itemsVisible / 2.0 + 0.49).toInt()).coerceAtLeast(0).coerceAtMost((recyclerData.results.size - 1));

        Log.v(TAG, "auto play index=$autoPlayIndex");
        val viewHolder = _recyclerResults.findViewHolderForAdapterPosition(autoPlayIndex) ?: return;
        Logger.i(TAG, "viewHolder=$viewHolder")
        if (viewHolder !is InsertedViewHolder<*>) {
            return;
        }

        if (viewHolder.childViewHolder !is PreviewVideoViewHolder && viewHolder.childViewHolder !is PreviewNestedVideoViewHolder) {
            return;
        }

        //TODO: Is this still necessary?
        if(viewHolder.childViewHolder is ContentPreviewViewHolder) {
            fragment.lifecycleScope.launch(Dispatchers.Main) {
                try {
                    (recyclerData.adapter as PreviewContentListAdapter?)?.preview(viewHolder.childViewHolder)
                } catch (e: Throwable) {
                    Logger.e(TAG, "playPreview failed", e)
                }
            }
        }
    }

    private fun stopVideo() {
        //TODO: Is this still necessary?
        (recyclerData.adapter as PreviewContentListAdapter?)?.stopPreview();
    }

    fun onPause() {
        stopVideo();
    }

    override fun cleanup() {
        super.cleanup();
        val viewCount = recyclerData.adapter.viewsToPrepend.size;
        detachAdapterEvents();
        recyclerData.adapter.viewsToPrepend.clear();
        recyclerData.adapter.notifyItemRangeRemoved(0, viewCount);
        (recyclerData.adapter as PreviewContentListAdapter?)?.release();
    }

    fun setPreviewsEnabled(previewsEnabled: Boolean) {
        if (!previewsEnabled)
            stopVideo();
        else
            playPreview();

        _previewsEnabled = previewsEnabled;
    }

    companion object {
        private const val TAG = "ContentFeedView";
        private const val UNDO_DURATION_MS = 5000;
    }
}