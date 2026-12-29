package com.futo.platformplayer.views.mobile

import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.core.view.doOnNextLayout
import com.futo.platformplayer.api.media.PlatformID
import com.futo.platformplayer.api.media.models.contents.IPlatformContent
import com.futo.platformplayer.constructs.Event0
import com.futo.platformplayer.downloads.VideoDownload
import com.futo.platformplayer.states.StateDownloads

// getDownloading() copies the queue. Share one snapshot across attached rows and refresh it on changes.
internal object FeedDownloadsV2 {
    private val main = Handler(Looper.getMainLooper())
    private val changed = Event0()
    private var source: StateDownloads? = null
    private var byUrl = emptyMap<String, VideoDownload>()
    private var byId = emptyMap<PlatformID, VideoDownload>()
    private val refresh = Runnable {
        source?.let {
            index(it.getDownloading())
            changed.emit()
        }
    }

    fun observe(owner: Any, onChanged: () -> Unit) {
        if (source == null) {
            val downloads = StateDownloads.instance
            source = downloads
            downloads.onDownloadsChanged.subscribe(this) { main.post(refresh) }
            downloads.onDownloadedChanged.subscribe(this) { main.post(refresh) }
            index(downloads.getDownloading())
        }
        changed.subscribe(owner, onChanged)
    }

    fun remove(owner: Any) {
        changed.remove(owner)
        if (!changed.hasListeners()) {
            source?.onDownloadsChanged?.remove(this)
            source?.onDownloadedChanged?.remove(this)
            source = null
            main.removeCallbacks(refresh)
            byUrl = emptyMap()
            byId = emptyMap()
        }
    }

    fun current(item: IPlatformContent): VideoDownload? =
        byUrl[item.url] ?: if (!item.id.value.isNullOrBlank()) byId[item.id] else null

    // A transfer waiting for Wi-Fi can enter the queue without a downloads-changed event.
    fun refreshAfterPicker(overlay: View) {
        if (overlay.visibility == View.VISIBLE) {
            (overlay.parent as? View)?.doOnNextLayout { refreshAfterPicker(overlay) }
        } else {
            refresh.run()
        }
    }

    private fun index(downloads: List<VideoDownload>) {
        byUrl = downloads.associateBy { it.videoEither.url }
        byId = downloads.associateBy { it.id }
    }
}
