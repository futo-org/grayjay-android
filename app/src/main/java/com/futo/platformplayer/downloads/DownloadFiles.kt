package com.futo.platformplayer.downloads

import java.io.File

/** On-disk checks for downloaded media files. Pure functions, no Android state. */
object DownloadFiles {
    /** True when [file] is on disk and not empty. A failed write can leave an empty file. */
    fun isOnDisk(file: File): Boolean = file.isFile && file.length() > 0;

    /**
     * True when there is at least one media file and each one is on disk and not empty.
     * [mediaPaths] are the video and audio file paths of one downloaded item.
     */
    fun allOnDisk(mediaPaths: List<String>): Boolean =
        mediaPaths.isNotEmpty() && mediaPaths.all { isOnDisk(File(it)) };
}
