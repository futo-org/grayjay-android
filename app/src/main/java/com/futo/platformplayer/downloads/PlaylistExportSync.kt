package com.futo.platformplayer.downloads

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.futo.platformplayer.api.media.models.video.IPlatformVideo
import com.futo.platformplayer.api.media.models.video.SerializedPlatformVideo
import com.futo.platformplayer.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException

class PlaylistExportSync(private val context: Context) {
    suspend fun export(
        descriptor: PlaylistExportDescriptor,
        playlistName: String,
        videos: List<SerializedPlatformVideo>,
        downloaded: List<VideoLocal>,
        isRegistered: () -> Boolean,
        save: () -> Unit,
        onProgress: ((Double) -> Unit)? = null,
        onExportStarted: suspend () -> Unit = {}
    ): Int {
        suspend fun checkActive() {
            currentCoroutineContext().ensureActive()
            if (!isRegistered()) throw CancellationException("Playlist export sync stopped")
        }

        var exportStarted = false
        suspend fun startExport() {
            checkActive()
            if (!exportStarted) {
                onExportStarted()
                exportStarted = true
            }
        }

        checkActive()
        val parent = DocumentFile.fromTreeUri(context, Uri.parse(descriptor.url))
            ?.takeIf { it.isDirectory && it.canWrite() }
            ?: throw IOException("Export folder is unavailable. Select it again to restore access.")
        val directoryName = PlaylistExportFormat.directoryName(playlistName)
        val previous = descriptor.directoryName?.let { parent.findFile(it) }?.takeIf { it.isDirectory }
            ?: descriptor.pendingDirectoryName?.let { parent.findFile(it) }?.takeIf { it.isDirectory }
        val root = previous ?: parent.createDirectory(availableDirectoryName(parent, directoryName))
            ?: throw IOException("Could not create playlist export folder")
        val actualName = root.name ?: throw IOException("Missing playlist folder name")
        if (descriptor.directoryName != actualName || descriptor.pendingDirectoryName != null) {
            descriptor.directoryName = actualName
            descriptor.pendingDirectoryName = null
            save()
        }

        if (root.name == PlaylistExportFormat.baseName(playlistName, descriptor.playlistId)) {
            val newName = availableDirectoryName(parent, directoryName)
            // Persist the destination before renaming so an interrupted rename can be recovered.
            descriptor.pendingDirectoryName = newName
            save()
            checkActive()
            if (root.renameTo(newName)) descriptor.directoryName = root.name ?: newName
            descriptor.pendingDirectoryName = null
            save()
        }

        val files = root.listFiles().associateBy { it.name }.toMutableMap()
        val tracks = mutableListOf<PlaylistExportFormat.Entry>()
        val retained = mutableSetOf<String>()
        var failures = 0
        for ((index, video) in videos.withIndex()) {
            checkActive()
            onProgress?.invoke(0.99 * index / videos.size.coerceAtLeast(1))
            val local = downloaded.firstOrNull { matchesDownload(video, it) } ?: continue
            val key = video.url
            val oldName = descriptor.files[key]
            var file = oldName?.let { files[it] }?.takeIf { it.isFile && it.length() > 0 }
            if (file == null) {
                try {
                    val exporter = VideoExport(local, local.videoSource.firstOrNull(),
                        local.audioSource.firstOrNull(), local.subtitlesSources.firstOrNull()).apply {
                        audioOnly = descriptor.type != ExportType.NORMAL
                    }
                    var trackProgress = 0.0
                    startExport()
                    file = exporter.export(context, documentRoot = root,
                        baseName = PlaylistExportFormat.baseName(video.name, key),
                        onProgress = { progress ->
                            trackProgress = maxOf(trackProgress, progress.coerceIn(0.0, 1.0))
                            onProgress?.invoke(0.99 * (index + trackProgress) / videos.size.coerceAtLeast(1))
                        })
                    checkActive()
                    val name = file.name ?: throw IOException("Export provider did not return a filename")
                    descriptor.files = descriptor.files + (key to name)
                    files[name] = file
                    save()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Logger.e("PlaylistExportSync", "Could not export ${video.name}", error)
                    failures++
                    continue
                }
            }
            retained.add(key)
            tracks.add(PlaylistExportFormat.Entry(video.duration, video.author.name, video.name,
                file.name ?: throw IOException("Missing exported filename")))
        }

        checkActive()
        if (descriptor.type == ExportType.MUSIC_PLAYLIST) {
            // Store the provider's actual name: SAF providers may append or adjust extensions.
            val old = descriptor.playlistFileName?.let { files[it] }
            val content = PlaylistExportFormat.m3u(tracks, playlistName)
            val existingContent = old?.let {
                context.contentResolver.openInputStream(it.uri)?.bufferedReader(Charsets.UTF_8)?.use { reader -> reader.readText() }
            }
            if (existingContent != content) {
                startExport()
                val document = old ?: root.createFile("audio/x-mpegurl", "playlist.m3u")
                    ?: throw IOException("Could not create M3U playlist")
                val stream = context.contentResolver.openOutputStream(document.uri, "wt")
                    ?: throw IOException("Could not write M3U playlist")
                stream.bufferedWriter(Charsets.UTF_8).use { it.write(content) }
                descriptor.playlistFileName = document.name ?: throw IOException("Missing playlist filename")
                save()
            }
        }

        // Only remove files recorded by this sync, and keep failed tracks available for retry.
        val currentUrls = videos.map { it.url }.toSet()
        for ((key, name) in descriptor.files.toMap()) {
            checkActive()
            if (key in currentUrls || key in retained) continue
            val obsolete = files[name]
            if (obsolete == null || obsolete.delete()) {
                descriptor.files = descriptor.files - key
                save()
            } else {
                failures++
            }
        }
        onProgress?.invoke(1.0)
        return failures
    }

    private fun availableDirectoryName(parent: DocumentFile, name: String): String {
        val names = parent.listFiles().mapNotNull { it.name }.toSet()
        var candidate = name
        var suffix = 2
        while (names.any { it.equals(candidate, ignoreCase = true) }) candidate = "$name (${suffix++})"
        return candidate
    }

    companion object {
        fun matchesDownload(video: IPlatformVideo, downloaded: VideoLocal): Boolean =
            (!video.id.value.isNullOrBlank() && video.id == downloaded.id) || video.url == downloaded.url
    }
}
