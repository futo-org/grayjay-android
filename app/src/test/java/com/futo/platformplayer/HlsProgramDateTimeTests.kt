package com.futo.platformplayer

import com.futo.platformplayer.parsers.HLS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HlsProgramDateTimeTests {
    private fun parse(programDateTime: String) = HLS.parseVariantPlaylist("""
        #EXTM3U
        #EXT-X-VERSION:3
        #EXT-X-TARGETDURATION:10
        #EXT-X-PROGRAM-DATE-TIME:$programDateTime
        #EXTINF:10.000,
        0.ts
        #EXT-X-ENDLIST
    """.trimIndent(), "https://example.com/playlist.m3u8")

    @Test
    fun dateWithTimeZone_keepsItsInstant() {
        val playlist = parse("2018-08-09T01:38:35.966+02:00")
        assertEquals("2018-08-08T23:38:35.966Z", playlist.programDateTime!!.toInstant().toString())
    }

    @Test
    fun dateWithoutTimeZone_isReadAsUtc() {
        val playlist = parse("2018-08-09T01:38:35.966")
        assertEquals("2018-08-09T01:38:35.966Z", playlist.programDateTime!!.toInstant().toString())
        assertEquals(1, playlist.segments.count { it is HLS.MediaSegment })
    }

    @Test
    fun unreadableDate_isIgnored() {
        val playlist = parse("yesterday")
        assertNull(playlist.programDateTime)
        assertEquals(1, playlist.segments.count { it is HLS.MediaSegment })
    }
}
