package com.futo.platformplayer

import com.futo.platformplayer.api.media.PlatformID
import com.futo.platformplayer.api.media.models.PlatformAuthorLink
import com.futo.platformplayer.api.media.models.Thumbnail
import com.futo.platformplayer.api.media.models.Thumbnails
import com.futo.platformplayer.api.media.models.channels.SerializedChannel
import com.futo.platformplayer.api.media.models.contents.ContentType
import com.futo.platformplayer.api.media.models.contents.IPlatformContent
import com.futo.platformplayer.api.media.models.video.SerializedPlatformPost
import com.futo.platformplayer.api.media.models.video.SerializedPlatformVideo
import com.futo.platformplayer.api.media.structures.DedupContentPager
import com.futo.platformplayer.api.media.structures.PlatformContentPager
import com.futo.platformplayer.models.Subscription
import com.futo.platformplayer.serializers.PlatformContentSerializer
import com.futo.platformplayer.subscription.SmartSubscriptionAlgorithm
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime

class PostTests {
    private val storeJson = Json { ignoreUnknownKeys = true; encodeDefaults = true };

    private fun author(id: String) = PlatformAuthorLink(PlatformID("YouTube", id), id, "https://www.youtube.com/channel/$id");
    private fun post(id: String, channel: String = "a", name: String = "") = SerializedPlatformPost(
        PlatformID("YouTube", id, "plugin"), name, "https://www.youtube.com/post/$id", "", OffsetDateTime.now().minusHours(3),
        author(channel), "Text of $id", listOf(Thumbnails(arrayOf(Thumbnail("https://image", 100)))), listOf("https://image"));
    private fun video(id: String) = SerializedPlatformVideo(id = PlatformID("YouTube", id, "plugin"), name = "Same title",
        author = author("a"), datetime = OffsetDateTime.now(), url = "https://www.youtube.com/watch?v=$id", duration = 60, viewCount = 0);
    private fun dedup(vararg items: IPlatformContent) = DedupContentPager(PlatformContentPager(items.toList()), listOf("plugin")).getResults();

    private fun subscription() = Subscription(SerializedChannel(PlatformID("YouTube", "a", "plugin"), "Test", null, null, 0, null, "https://www.youtube.com/channel/a", mapOf(), listOf()));
    private fun daysAgo(days: Long) = OffsetDateTime.now().minusDays(days);

    @Test fun postsWithoutTitleAreNotDuplicates() {
        assertEquals(3, dedup(post("1", "a"), post("2", "a"), post("3", "b")).size);
    }
    @Test fun samePostIsShownOnce() {
        assertEquals(1, dedup(post("1"), post("1")).size);
    }
    @Test fun titlesAreStillCompared() {
        assertEquals(1, dedup(video("1"), video("2")).size);
        assertEquals(1, dedup(post("1", name = "Title"), post("2", name = "Title")).size);
    }

    @Test fun postSurvivesTheSubscriptionCache() {
        val serializer = PlatformContentSerializer();
        val result = storeJson.decodeFromString(serializer, storeJson.encodeToString(serializer, post("1")));
        assertTrue(result is SerializedPlatformPost);
        assertEquals(ContentType.POST, result.contentType);
        assertEquals("Text of 1", (result as SerializedPlatformPost).description);
        assertEquals(listOf("https://image"), result.images);
    }

    @Test fun existingSubscriptionsStartFetchingPosts() {
        val old = storeJson.encodeToString(Subscription.serializer(), subscription()).replace("doFetchPostsDefaultOn\":true", "doFetchPosts\":false");
        assertTrue(old.contains("\"doFetchPosts\":false"));
        assertTrue(storeJson.decodeFromString(Subscription.serializer(), old).doFetchPosts);
    }
    @Test fun turningPostsOffIsRemembered() {
        val json = storeJson.encodeToString(Subscription.serializer(), subscription().apply { doFetchPosts = false });
        assertFalse(storeJson.decodeFromString(Subscription.serializer(), json).doFetchPosts);
    }

    @Test fun quietChannelsAreStillCheckedForPosts() {
        val sub = subscription();
        assertTrue(sub.shouldFetchPosts());

        sub.lastPost = daysAgo(20);
        sub.lastPostUpdate = OffsetDateTime.now();
        assertFalse(sub.shouldFetchPosts());
        sub.lastPostUpdate = daysAgo(1);
        assertTrue(sub.shouldFetchPosts());

        sub.lastPost = daysAgo(400);
        assertFalse(sub.shouldFetchPosts());
        sub.lastPostUpdate = daysAgo(3);
        assertTrue(sub.shouldFetchPosts());

        sub.lastPost = OffsetDateTime.MIN; //No posts found
        assertTrue(sub.shouldFetchPosts());
        sub.doFetchPosts = false;
        assertFalse(sub.shouldFetchPosts());
    }

    @Test fun postsLeaveRoomForVideos() {
        assertEquals(100, SmartSubscriptionAlgorithm.getPostLimit(140, 40));
        assertEquals(35, SmartSubscriptionAlgorithm.getPostLimit(140, 130));
        assertEquals(35, SmartSubscriptionAlgorithm.getPostLimit(140, 500));
    }

    @Test fun voteUrls() {
        assertTrue(PostUrl.isVoteUrl("https://www.youtube.com/post/Ugkx1#vote"));
        assertEquals("https://www.youtube.com/post/Ugkx1", PostUrl.withoutVote("https://www.youtube.com/post/Ugkx1#vote"));
        assertFalse(PostUrl.isVoteUrl("https://www.youtube.com/post/Ugkx1"));
        assertFalse(PostUrl.isVoteUrl("https://example.com/#vote"));
    }

    @Test fun postUrls() {
        assertTrue(PostUrl.isPostUrl("https://www.youtube.com/post/UgkxxyDiF5-4Hox6uG8bv1kZkB447tpcVy2v"));
        assertTrue(PostUrl.isPostUrl("https://youtube.com/post/Ugkx?si=abc"));
        assertFalse(PostUrl.isPostUrl("https://www.youtube.com/watch?v=S4Qf8o4QSDs"));
        assertFalse(PostUrl.isPostUrl("https://www.youtube.com/@posts/posts"));
        assertFalse(PostUrl.isPostUrl("https://example.com/post/1"));
    }
}
