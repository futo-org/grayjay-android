package com.futo.platformplayer

import com.futo.platformplayer.api.media.PlatformID
import com.futo.platformplayer.api.media.models.channels.SerializedChannel
import com.futo.platformplayer.models.Subscription
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionUrlTests {
    private val clean = "https://rumble.com/c/JeremyHambly";
    private val tagged = "$clean?e9s=src_v1_cbl";

    private fun channel(url: String, idValue: String = "JeremyHambly", alternatives: List<String> = listOf()) =
        SerializedChannel(PlatformID("Rumble", idValue, "plugin", 4, 1), "Test", null, null, 0, null, url, mapOf(), alternatives);

    @Test fun trackingParametersAreRemoved() {
        assertEquals(clean, SerializedChannel.normalizeUrl(tagged));
        assertEquals(clean, SerializedChannel.normalizeUrl("$clean/?e9s=a&b=c"));
        assertEquals("https://rumble.com/user/Test", SerializedChannel.normalizeUrl("https://rumble.com/user/Test?e9s=a"));
    }

    @Test fun otherUrlsAreUntouched() {
        for(url in listOf(clean, "https://www.youtube.com/channel/abc?x=1", "https://example.com/c/Test?id=5", "https://rumble.com/v123-test.html?e9s=a", ""))
            assertEquals(url, SerializedChannel.normalizeUrl(url));
    }

    @Test fun newSubscriptionIsSavedClean() {
        val saved = SerializedChannel.fromChannel(channel(tagged, "JeremyHambly?e9s=src_v1_cbl"));
        assertEquals(clean, saved.url);
        assertEquals("JeremyHambly", saved.id.value);
        assertEquals("plugin", saved.id.pluginId);
        assertEquals(4, saved.id.claimType);
        assertEquals(1, saved.id.claimFieldType);
    }

    @Test fun subscriptionMatchesBothForms() {
        for(sub in listOf(Subscription(channel(clean)), Subscription(channel(tagged)))) {
            assertTrue(sub.isChannel(clean));
            assertTrue(sub.isChannel(tagged));
            assertTrue(sub.isChannel("https://rumble.com/c/jeremyhambly"));
            assertFalse(sub.isChannel("https://rumble.com/c/SomeoneElse"));
            assertFalse(sub.isChannel("https://rumble.com/user/JeremyHambly"));
        }
    }

    @Test fun alternativeUrlsStillMatch() {
        assertTrue(Subscription(channel("https://a.com/1", alternatives = listOf("https://a.com/2"))).isChannel("https://a.com/2"));
    }
}
