package com.futo.platformplayer

import com.futo.platformplayer.api.media.PlatformID
import com.futo.platformplayer.api.media.models.PlatformAuthorLink
import com.futo.platformplayer.api.media.models.video.SerializedPlatformVideo
import com.futo.platformplayer.subsexchange.ChannelResult
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime

class ChannelResultTests {
    private val channelUrl = "https://www.youtube.com/channel/test";

    private fun video(duration: Long, authorThumbnail: String?) = SerializedPlatformVideo(
        id = PlatformID("YouTube", "id"),
        name = "Test",
        author = PlatformAuthorLink(PlatformID("YouTube", "channel"), "Channel", channelUrl, authorThumbnail),
        datetime = OffsetDateTime.now(),
        url = "https://www.youtube.com/watch?v=id",
        duration = duration,
        viewCount = 1
    );
    private fun result(vararg videos: SerializedPlatformVideo) = ChannelResult(OffsetDateTime.now(), channelUrl, videos.toList());

    @Test fun rssVideosAreUnreliable() {
        assertTrue(result(video(0, "")).hasUnreliableDates());
        assertTrue(result(video(0, null)).hasUnreliableDates());
    }

    @Test fun singleRssVideoMakesResultUnreliable() {
        assertTrue(result(video(120, "https://thumb"), video(0, "")).hasUnreliableDates());
    }

    @Test fun channelPageVideosAreReliable() {
        assertFalse(result(video(120, "https://thumb")).hasUnreliableDates());
        assertFalse(result(video(120, "")).hasUnreliableDates());
    }

    @Test fun upcomingStreamsAreReliable() {
        //The exchange format drops isLive, leaving only the zero duration
        assertFalse(result(video(0, "https://thumb")).hasUnreliableDates());
    }

    @Test fun emptyResultIsReliable() {
        assertFalse(result().hasUnreliableDates());
    }
}
