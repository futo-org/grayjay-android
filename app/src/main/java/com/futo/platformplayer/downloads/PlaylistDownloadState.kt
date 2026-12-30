package com.futo.platformplayer.downloads

/**
 * Download state of one playlist, counted per video from the files on disk.
 * A playlist download record alone does not make a video downloaded: a failed write, a skipped
 * video or a partial copy from another device leaves the record but no file.
 */
class PlaylistDownloadState<T>(
    /** Videos of the playlist, one per video (repeats removed). */
    val videos: List<T>,
    /** Videos with all their files on disk. */
    val downloaded: List<T>,
    /** Videos with no complete files on disk. */
    val missing: List<T>,
    val hasRecord: Boolean,
    val isDownloading: Boolean
) {
    val total: Int get() = videos.size;
    val downloadedCount: Int get() = downloaded.size;

    val kind: Kind get() = when {
        isDownloading -> Kind.DOWNLOADING
        total == 0 -> if (hasRecord) Kind.COMPLETE else Kind.NONE
        missing.isEmpty() -> Kind.COMPLETE
        downloaded.isNotEmpty() || hasRecord -> Kind.PARTIAL
        else -> Kind.NONE
    };

    /** Text for the playlist header, for example "3/5 downloaded". Null when nothing is downloaded and nothing is asked. */
    val summary: String? get() =
        if (total == 0 || (downloaded.isEmpty() && !hasRecord && !isDownloading)) null else "$downloadedCount/$total downloaded";

    enum class Kind {
        /** No video is downloaded and there is no playlist download. */
        NONE,
        /** Some videos are in the download queue. */
        DOWNLOADING,
        /** Some videos have files, some do not. A tap downloads only the missing videos. */
        PARTIAL,
        /** All videos have files. */
        COMPLETE
    }

    companion object {
        /**
         * True when a playlist download must queue a video. A video with a download record (also one downloaded
         * alone, before it was added to the playlist) is not queued again, unless [includeMissingFiles] and its files are not on disk.
         */
        fun needsDownload(hasRecord: Boolean, isOnDisk: Boolean, includeMissingFiles: Boolean): Boolean =
            !hasRecord || (includeMissingFiles && !isOnDisk);

        fun <T> of(videos: List<T>, key: (T) -> String, isOnDisk: (T) -> Boolean, hasRecord: Boolean, isDownloading: Boolean): PlaylistDownloadState<T> {
            val unique = videos.distinctBy(key);
            val (downloaded, missing) = unique.partition(isOnDisk);
            return PlaylistDownloadState(unique, downloaded, missing, hasRecord, isDownloading);
        }
    }
}
