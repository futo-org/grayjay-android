package com.futo.platformplayer.downloads

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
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
        save: () -> Unit
    ): Int {
        suspend fun checkActive() {
            currentCoroutineContext().ensureActive()
            if (!isRegistered()) throw CancellationException("Playlist export sync stopped")
        }

        checkActive()
        val parent = DocumentFile.fromTreeUri(context, Uri.parse(descriptor.url))
            ?.takeIf { it.isDirectory && it.canWrite() }
            ?: throw IOException("Export folder is unavailable. Select it again to restore access.")
        val directoryName = descriptor.directoryName ?: PlaylistExportFormat.baseName(playlistName, descriptor.playlistId)
        val root = parent.findFile(directoryName)?.takeIf { it.isDirectory }
            ?: parent.createDirectory(directoryName)
            ?: throw IOException("Could not create playlist export folder")
        descriptor.directoryName = root.name ?: directoryName
        save()

        val files = root.listFiles().associateBy { it.name }.toMutableMap()
        val tracks = mutableListOf<PlaylistExportFormat.Entry>()
        val retained = mutableSetOf<String>()
        var failures = 0
        for (video in videos) {
            checkActive()
            val local = downloaded.firstOrNull { it.url == video.url } ?: continue
            val key = video.url
            val oldName = descriptor.files[key]
            var file = oldName?.let { files[it] }?.takeIf { it.isFile && it.length() > 0 }
            if (file == null) {
                try {
                    val exporter = VideoExport(local, local.videoSource.firstOrNull(),
                        local.audioSource.firstOrNull(), local.subtitlesSources.firstOrNull()).apply {
                        audioOnly = descriptor.type != ExportType.NORMAL
                    }
                    file = exporter.export(context, documentRoot = root,
                        baseName = PlaylistExportFormat.baseName(video.name, key))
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
            val document = old ?: root.createFile("audio/x-mpegurl", "playlist.m3u")
                ?: throw IOException("Could not create M3U playlist")
            val content = PlaylistExportFormat.m3u(tracks)
            val stream = context.contentResolver.openOutputStream(document.uri, "wt")
                ?: throw IOException("Could not write M3U playlist")
            stream.bufferedWriter(Charsets.UTF_8).use { it.write(content) }
            descriptor.playlistFileName = document.name ?: throw IOException("Missing playlist filename")
            save()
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
        return failures
    }
}
