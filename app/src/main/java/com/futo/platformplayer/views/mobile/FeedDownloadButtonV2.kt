package com.futo.platformplayer.views.mobile

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.ViewGroup
import androidx.appcompat.widget.AppCompatImageButton
import androidx.core.view.ancestors
import androidx.core.view.children
import com.futo.platformplayer.BuildConfig
import com.futo.platformplayer.R
import com.futo.platformplayer.UISlideOverlays
import com.futo.platformplayer.api.media.IPluginSourced
import com.futo.platformplayer.api.media.models.contents.IPlatformContent
import com.futo.platformplayer.api.media.models.video.IPlatformVideo
import com.futo.platformplayer.api.media.models.video.IPlatformVideoDetails
import com.futo.platformplayer.api.media.models.video.LocalVideoDetails
import com.futo.platformplayer.api.media.platforms.js.JSClient
import com.futo.platformplayer.downloads.VideoDownload
import com.futo.platformplayer.downloads.VideoDownload.State
import com.futo.platformplayer.downloads.VideoLocal
import com.futo.platformplayer.fragment.mainactivity.main.DownloadsFragment
import com.futo.platformplayer.fragment.mainactivity.main.VideoDetailFragment
import com.futo.platformplayer.helpers.VideoHelper
import com.futo.platformplayer.states.StateApp
import com.futo.platformplayer.states.StateDownloads
import com.futo.platformplayer.states.StatePlatform

class FeedDownloadButtonV2(context: Context, attrs: AttributeSet) : AppCompatImageButton(context, attrs) {
    private val actionTint = backgroundTintList
    private var content: IPlatformContent? = null
    private var available = false
    private var observing = false
    private var download: VideoDownload? = null
    private var indicator: FeedDownloadProgressV2? = null
    private var visibleOnScreen = false
    private var status: State? = null

    init {
        setOnClickListener { onDownloadClick() }
    }

    internal fun bind(item: IPlatformContent?, planned: Boolean, saved: Boolean) {
        available = item is IPlatformVideo && !planned && canShowFeedDownload(item)
        content = item?.takeIf { available || saved }
        if (isAttachedToWindow) observe()
        else showStatus(null, saved)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        observe()
    }

    override fun onDetachedFromWindow() {
        stopObserving()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        visibleOnScreen = isVisible
        indicator?.setVisible(isVisible)
    }

    override fun onDraw(canvas: Canvas) {
        val progress = indicator
        if (progress != null) progress.draw(canvas) else super.onDraw(canvas)
    }

    internal fun showStatus(current: VideoDownload?, saved: Boolean) {
        if (isAttachedToWindow) watch(current)
        val state = current?.state ?: if (saved) State.COMPLETED else null
        visibility = if (content != null && (available || state != null)) VISIBLE else GONE
        if (state != status) {
            status = state
            backgroundTintList = if (state == State.COMPLETED) {
                ColorStateList.valueOf(context.getColor(R.color.v2_accent))
            } else actionTint
            val icon = when (state) {
                null -> R.drawable.ic_feed_download_v2
                State.QUEUED -> R.drawable.ic_sync_down
                State.ERROR -> R.drawable.ic_error
                State.COMPLETED -> R.drawable.ic_feed_download_done_v2
                else -> null
            }
            if (icon != null) {
                indicator?.setVisible(false)
                indicator = null
                setImageResource(icon)
            } else if (indicator == null) {
                indicator = FeedDownloadProgressV2(this).also { it.setVisible(visibleOnScreen) }
            }
        }
        when (state) {
            null -> contentDescription = context.getString(R.string.cd_button_download)
            State.COMPLETED -> contentDescription = context.getString(R.string.v2_download_saved)
            State.QUEUED -> describeStatus(context.getString(R.string.queued))
            State.ERROR -> describeStatus(context.getString(R.string.error))
            State.PREPARING -> {
                indicator?.setProgress(0.0, animate = false)
                describeStatus(context.getString(R.string.loading))
            }
            State.DOWNLOADING -> updateProgress(current?.progress ?: 0.0, animate = false)
            State.VALIDATING, State.FINALIZING -> {
                indicator?.setProgress(1.0, animate = false)
                describeStatus(context.getString(if (state == State.VALIDATING) R.string.v2_download_validating else R.string.v2_download_finalizing))
            }
        }
        invalidate()
    }

    private fun observe() {
        if (content == null) {
            stopObserving()
            showStatus(null, false)
            return
        }
        if (!observing) {
            observing = true
            FeedDownloadsV2.observe(this, ::refresh)
        }
        refresh()
    }

    private fun stopObserving() {
        if (observing) FeedDownloadsV2.remove(this)
        observing = false
        watch(null)
        indicator?.setVisible(false)
    }

    private fun refresh() {
        val item = content ?: return
        val saved = StateDownloads.instance.isDownloaded(item.id)
        showStatus(FeedDownloadsV2.current(item), saved)
    }

    private fun watch(current: VideoDownload?) {
        if (download === current) return
        download?.onProgressChanged?.remove(this)
        download?.onStateChanged?.remove(this)
        download = current
        if (current == null) return
        current.onStateChanged.subscribe(this) {
            post {
                if (download === current) showStatus(current, false)
            }
        }
        current.onProgressChanged.subscribe(this) { fraction ->
            post {
                if (download === current && current.state == State.DOWNLOADING) {
                    updateProgress(fraction, animate = true)
                }
            }
        }
    }

    private fun updateProgress(fraction: Double, animate: Boolean) {
        val progress = indicator ?: return
        progress.setProgress(fraction, animate)
        describeStatus(context.getString(R.string.downloading) + " " + progress.percentage)
    }

    private fun describeStatus(description: String) {
        contentDescription = context.getString(R.string.downloads) + ", " + description
    }

    private fun onDownloadClick() {
        val item = content ?: return
        if (status != null) {
            StateApp.instance.activity?.apply {
                if (_fragVideoDetail.state == VideoDetailFragment.State.MAXIMIZED) {
                    _fragVideoDetail.minimizeVideoDetail()
                }
                navigate<DownloadsFragment>()
            }
            return
        }
        if (!available || item !is IPlatformVideo) return
        val overlay = ancestors.filterIsInstance<ViewGroup>().mapNotNull { parent ->
            parent.children.firstOrNull { it.id == R.id.overlay_container } as? ViewGroup
        }.firstOrNull() ?: return
        UISlideOverlays.showDownloadVideoOverlay(item, overlay, useDetails = true)
    }
}

internal fun canShowFeedDownload(video: IPlatformVideo, limited: Boolean = BuildConfig.IS_PLAYSTORE_BUILD): Boolean {
    if (video.isLive || video.url.isBlank() || video is VideoLocal || video is LocalVideoDetails ||
        video.id.pluginId == "LOCAL") return false
    if (limited) {
        val config = (video as? IPluginSourced)?.sourceConfig
            ?: (video.id.pluginId?.let { StatePlatform.instance.getClientOrNull(it) } as? JSClient)?.config
            ?: return false
        if (config.reduceFunctionsInLimitedVersion) return false
    }
    return video !is IPlatformVideoDetails || VideoHelper.isDownloadable(video)
}
