package com.futo.platformplayer

import com.futo.platformplayer.api.media.platforms.js.internal.JSHttpClient
import org.junit.Assert.assertEquals
import org.junit.Test

class PluginCookieHeaderTests {
    private fun merge(existing: String, vararg stored: Pair<String, String>) =
        JSHttpClient.mergeCookieHeader(existing, linkedMapOf(*stored)).split("; ").toSet()

    @Test fun cookieSetByPluginWinsOverStoredCookieOfSameName() =
        assertEquals(setOf("PREF=hl=en&gl=US", "SID=login"), merge("PREF=hl=en&gl=US", "PREF" to "hl=de", "SID" to "login"))

    @Test fun storedCookiesAreAddedToOtherPluginCookies() =
        assertEquals(setOf("a=1", "SID=login"), merge("a=1;", "SID" to "login"))
}
