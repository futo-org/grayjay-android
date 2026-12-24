package com.futo.platformplayer

import com.futo.platformplayer.downloads.DownloadFiles
import com.futo.platformplayer.downloads.PlaylistDownloadState
import com.futo.platformplayer.downloads.PlaylistDownloadState.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PlaylistDownloadStateTests {
    @get:Rule val tmp = TemporaryFolder();

    private fun state(videos: List<String>, onDisk: Set<String>, hasRecord: Boolean, isDownloading: Boolean = false) =
        PlaylistDownloadState.of(videos, { it }, { onDisk.contains(it) }, hasRecord, isDownloading);

    @Test
    fun recordWithMissingFiles_isPartial_andListsOnlyMissingVideos() {
        //A playlist download record, parts 2 and 3 on disk, parts 1 and 4 not.
        val s = state(listOf("p1", "p2", "p3", "p4"), setOf("p2", "p3"), hasRecord = true);
        assertEquals(Kind.PARTIAL, s.kind);
        assertEquals("2/4 downloaded", s.summary);
        assertEquals(listOf("p1", "p4"), s.missing);
        assertEquals(listOf("p2", "p3"), s.downloaded);
    }

    @Test
    fun recordWithNoFiles_isPartial_notDownloaded() {
        //A sync-only record where the other device sent no file.
        val s = state(listOf("a", "b", "c"), setOf(), hasRecord = true);
        assertEquals(Kind.PARTIAL, s.kind);
        assertEquals("0/3 downloaded", s.summary);
    }

    @Test
    fun kindAndSummary_forEachState() {
        val videos = listOf("a", "b");
        assertEquals(Kind.NONE, state(videos, setOf(), hasRecord = false).kind);
        assertNull(state(videos, setOf(), hasRecord = false).summary);
        assertEquals(Kind.PARTIAL, state(videos, setOf("a"), hasRecord = false).kind);
        assertEquals(Kind.COMPLETE, state(videos, setOf("a", "b"), hasRecord = true).kind);
        assertEquals(Kind.COMPLETE, state(videos, setOf("a", "b"), hasRecord = false).kind);
        assertEquals("2/2 downloaded", state(videos, setOf("a", "b"), hasRecord = true).summary);

        val downloading = state(videos, setOf("a"), hasRecord = true, isDownloading = true);
        assertEquals(Kind.DOWNLOADING, downloading.kind);
        assertEquals("1/2 downloaded", downloading.summary);
    }

    @Test
    fun repeatedVideos_countOnce() {
        val s = state(listOf("a", "b", "a"), setOf("a"), hasRecord = true);
        assertEquals(2, s.total);
        assertEquals(listOf("b"), s.missing);
    }

    @Test
    fun emptyPlaylist_hasNoSummary() {
        assertEquals(Kind.COMPLETE, state(listOf(), setOf(), hasRecord = true).kind);
        assertEquals(Kind.NONE, state(listOf(), setOf(), hasRecord = false).kind);
        assertNull(state(listOf(), setOf(), hasRecord = true).summary);
    }

    @Test
    fun allOnDisk_needsEachFileOnDiskAndNotEmpty() {
        val dir = tmp.newFolder("downloads");
        val video = File(dir, "v.mp4").apply { writeText("video") }.absolutePath;
        val audio = File(dir, "a.webm").apply { writeText("audio") }.absolutePath;
        val empty = File(dir, "empty.mp4").apply { createNewFile() }.absolutePath; //A failed write can leave an empty file.
        val gone = File(dir, "gone.webm").absolutePath;

        assertTrue(DownloadFiles.allOnDisk(listOf(video, audio)));
        assertFalse(DownloadFiles.allOnDisk(listOf(video, gone)));
        assertFalse(DownloadFiles.allOnDisk(listOf(empty)));
        assertFalse(DownloadFiles.allOnDisk(listOf()));
    }

    @Test
    fun videoDownloadedAlone_thenAddedToPlaylist_countsAndIsNotQueuedAgain() {
        //"b" was downloaded alone (no playlist group). The playlist state looks up files by video id, not by group.
        val s = state(listOf("a", "b", "c"), setOf("b"), hasRecord = true);
        assertEquals("1/3 downloaded", s.summary);
        assertEquals(listOf("a", "c"), s.missing);

        //Playlist download: a record with files on disk is never queued again.
        assertFalse(PlaylistDownloadState.needsDownload(hasRecord = true, isOnDisk = true, includeMissingFiles = true));
        assertFalse(PlaylistDownloadState.needsDownload(hasRecord = true, isOnDisk = true, includeMissingFiles = false));
        //Background check: a record without files is not queued; only a user action queues it.
        assertFalse(PlaylistDownloadState.needsDownload(hasRecord = true, isOnDisk = false, includeMissingFiles = false));
        assertTrue(PlaylistDownloadState.needsDownload(hasRecord = true, isOnDisk = false, includeMissingFiles = true));
        assertTrue(PlaylistDownloadState.needsDownload(hasRecord = false, isOnDisk = false, includeMissingFiles = false));
    }
}
