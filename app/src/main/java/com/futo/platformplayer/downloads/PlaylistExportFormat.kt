package com.futo.platformplayer.downloads

import com.futo.platformplayer.helpers.FileHelper.Companion.sanitizeFileName
import java.security.MessageDigest

object PlaylistExportFormat {
    data class Entry(val duration: Long, val artist: String, val title: String, val fileName: String)

    fun directoryName(title: String): String = title.sanitizeFileName(true)
        .trimStart { it.isWhitespace() || it == '.' || it == '#' }.take(60)
        .trimEnd { it.isWhitespace() || Character.isHighSurrogate(it) }.ifBlank { "playlist" }

    fun baseName(title: String, identity: String): String {
        val name = title.sanitizeFileName(true).trimStart('.', '#').take(60).trimEnd { Character.isHighSurrogate(it) }.ifBlank { "playlist" }
        val hash = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
            .take(8).joinToString("") { "%02x".format(it) }
        return "$name [$hash]"
    }

    fun m3u(entries: List<Entry>, playlistName: String): String = buildString {
        append("#EXTM3U\n")
        append("#PLAYLIST:${singleLine(playlistName)}\n")
        for (entry in entries) {
            require(entry.fileName.isNotBlank() && entry.fileName.none { it == '\n' || it == '\r' || it == '/' || it == '\\' })
            require(!entry.fileName.startsWith('#') && entry.fileName != "." && entry.fileName != "..")
            append("#EXTINF:${entry.duration.coerceAtLeast(-1)},${singleLine(entry.artist)} - ${singleLine(entry.title)}\n")
            append("${entry.fileName}\n")
        }
    }

    private fun singleLine(value: String): String = value.replace('\r', ' ').replace('\n', ' ')
}
