package com.futo.platformplayer

import androidx.test.platform.app.InstrumentationRegistry
import com.futo.platformplayer.api.media.platforms.js.SourcePluginConfig
import com.futo.platformplayer.engine.V8Plugin
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class YouTubeHarborHomeDeviceTests(private val mode: String, private val requests: Int, private val fallback: Int) {
    @Test fun communityFallbackRespectsSettingsAndKeepsCredentialsPrivate() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val source = context.assets.open("sources/youtube/YoutubeScript.js").bufferedReader().use { it.readText() }
        fun section(start: String, end: String): String {
            val from = source.indexOf(start)
            check(from >= 0)
            val until = source.indexOf(end, from + start.length)
            check(until > from)
            return source.substring(from, until)
        }
        val snippets = section("let authenticationRecoveryActive", "source.homeInitialData") +
            section("source.getHome =", "source.getPolycentricTrending") +
            section("const HARBOR_HOME_URL", "const URL_TRENDING_CHANNEL")
        val fixture = instrumentation.context.assets.open("youtube-harbor-home-fixture.js").bufferedReader().use { it.readText() }
        val plugin = V8Plugin(context, SourcePluginConfig(name = "Harbor Home fallback fixture"), fixture)
        try {
            plugin.start()
            val result = JSONObject(plugin.executeString("runYouTubeHarborHomeFixture(${JSONObject.quote(snippets)}, ${JSONObject.quote(mode)})")!!)
            assertEquals(requests, result.getInt("harbor"))
            assertEquals(fallback, result.getInt("youtube"))
            assertEquals(0, result.getInt("privateRequests"))
            if (fallback == 0 && mode != "no-fallback") {
                assertEquals(when (mode) { "pagination" -> 12; "youtube-categories" -> 5; "youtube-category-failure" -> 2; else -> 3 }, result.getJSONArray("titles").length())
                assertEquals("Creator", result.getString("author"))
                assertEquals(-1, result.getInt("duration"))
                assertEquals(-1, result.getInt("views"))
            }
            if (mode == "youtube-categories") { assertEquals(2, result.getInt("categoryReads")); assertEquals("Video A0000000001", result.getJSONArray("titles").getString(1)); }
            if (mode == "youtube-category-failure") assertEquals(2, result.getInt("categoryReads"))
            if (mode == "pagination") { assertEquals(25, result.getInt("total")); assertEquals(25, result.getInt("unique")); }
            if (mode == "top-unavailable") { assertEquals(2, result.getInt("sort")); assertEquals("Video A0000000002", result.getJSONArray("titles").getString(0)); }
            if (mode == "cache") { assertEquals(1, result.getInt("secondHarbor")); assertEquals(3, result.getInt("secondMetadata")); }
            if (mode == "failure") assertEquals(2, result.getInt("secondHarbor"))
            if (mode == "disabled" || mode == "no-fallback") assertEquals(0, result.getInt("metadata"))
        } finally { plugin.stop() }
    }

    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Array<Any>> = listOf(
            arrayOf("default", 1, 0), arrayOf("disabled", 0, 1), arrayOf("no-fallback", 0, 0),
            arrayOf("cache", 1, 0), arrayOf("top-unavailable", 2, 0), arrayOf("failure", 2, 2),
            arrayOf("empty", 1, 1), arrayOf("deduplicate", 1, 0), arrayOf("pagination", 1, 0),
            arrayOf("metadata-failure", 1, 1), arrayOf("invalid-author", 1, 1),
            arrayOf("youtube-categories", 0, 0), arrayOf("youtube-category-failure", 0, 0),
            arrayOf("truncated", 2, 1), arrayOf("trailer-error", 2, 1), arrayOf("compressed", 2, 1)
        )
    }
}
