package com.futo.platformplayer.downloads

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class PlaylistExportDescriptor(
    val playlistId: String,
    val url: String,
    val type: ExportType,
    var directoryName: String? = null,
    var files: Map<String, String> = emptyMap(),
    var playlistFileName: String? = null,
    var pendingDirectoryName: String? = null
)

@Serializable
enum class ExportType(val id: Int) {
    @SerialName("NORMAl")
    NORMAL(0),
    MUSIC(1),
    MUSIC_PLAYLIST(2)
}
