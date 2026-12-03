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
class YouTubeHomeAuthenticationDeviceTests(private val mode: String, private val renewals: Int, private val reads: Int, private val outcome: String) {
    @Test fun signedInHomeRecoversBeforeFallingBack() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val script = context.assets.open("sources/youtube/YoutubeScript.js").bufferedReader().use { it.readText() }
        fun section(start: String, end: String): String {
            val from = script.indexOf(start)
            check(from >= 0)
            val until = script.indexOf(end, from + start.length)
            check(until > from)
            return script.substring(from, until)
        }
        val snippets = section("let authenticationRecoveryActive", "source.homeInitialData") +
            section("source.getHome =", "source.getPolycentricTrending") +
            section("function browseFeed(", "function requestSearch(") +
            section("function requestInitialData(", "function requestClientConfig(")
        val fixture = instrumentation.context.assets.open("youtube-home-auth-fixture.js").bufferedReader().use { it.readText() }
        val plugin = V8Plugin(context, SourcePluginConfig(name = "YouTube Home authentication fixture"), fixture)
        try {
            plugin.start()
            val result = JSONObject(plugin.executeString("runYouTubeHomeAuthFixture(${JSONObject.quote(snippets)}, ${JSONObject.quote(mode)})")!!)
            assertEquals(renewals, result.getInt("renewals"))
            assertEquals(reads, result.getInt("reads"))
            if (outcome == "login" || outcome == "other") {
                assertEquals(outcome, result.getString("error"))
                assertEquals(0, result.getInt("trending"))
            } else {
                assertFalse(result.has("error"))
                assertEquals(outcome, result.getString("kind"))
                assertEquals(if (outcome == "trending") 1 else 0, result.getInt("trending"))
                if (outcome == "home") assertEquals(if (mode == "guest-home") "public" else "personalized", result.getJSONArray("results").getString(0))
            }
        } finally { plugin.stop() }
    }

    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Array<Any>> = listOf(
            arrayOf("healthy", 0, 1, "home"),
            arrayOf("api-logged-out", 1, 2, "home"),
            arrayOf("api-401", 1, 2, "home"),
            arrayOf("api-no-contents", 1, 2, "home"),
            arrayOf("prefetch-logged-out", 0, 1, "home"),
            arrayOf("prefetch-logged-out-expired", 1, 2, "home"),
            arrayOf("prefetch-context", 0, 1, "home"),
            arrayOf("prefetch-context-expired", 1, 2, "home"),
            arrayOf("healthy-prefetch", 0, 0, "home"),
            arrayOf("empty-home", 0, 1, "trending"),
            arrayOf("guest-home", 0, 1, "home"),
            arrayOf("no-capability", 0, 1, "login"),
            arrayOf("no-callback", 0, 1, "login"),
            arrayOf("renewal-fails", 1, 1, "login"),
            arrayOf("retry-rejected", 1, 2, "login"),
            arrayOf("server-error", 0, 2, "other"),
            arrayOf("rate-limited", 0, 1, "other"),
            arrayOf("page-logged-out", 1, 2, "home"),
            arrayOf("page-401", 1, 2, "home"),
            arrayOf("expired-page", 1, 2, "home")
        )
    }
}

@RunWith(Parameterized::class)
class YouTubeInitializationAuthenticationDeviceTests(private val mode: String, private val renewals: Int, private val reads: Int, private val outcome: String) {
    @Test fun initializationRenewsOnlyAfterAFreshAuthenticationRejection() {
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
        val snippets = section("let authenticationRecoveryActive", "source.homeInitialData") + section("source.enable =", "source.saveState")
        val fixture = instrumentation.context.assets.open("youtube-home-auth-fixture.js").bufferedReader().use { it.readText() }
        val plugin = V8Plugin(context, SourcePluginConfig(name = "YouTube initialization authentication fixture"), fixture)
        try {
            plugin.start()
            val result = JSONObject(plugin.executeString("runYouTubeInitializationAuthFixture(${JSONObject.quote(snippets)}, ${JSONObject.quote(mode)})")!!)
            assertEquals(renewals, result.getInt("renewals"))
            assertEquals(reads, result.getInt("authenticatedReads"))
            if (outcome == "login" || outcome == "other") assertEquals(outcome, result.getString("error"))
            else { assertFalse(result.has("error")); assertEquals(outcome == "true", result.getBoolean("loggedIn")); }
        } finally { plugin.stop() }
    }

    companion object {
        @JvmStatic @Parameterized.Parameters(name = "initialization {0}")
        fun cases(): List<Array<Any>> = listOf(
            arrayOf("healthy", 0, 1, "true"), arrayOf("expired", 1, 2, "true"),
            arrayOf("unauthorized", 1, 2, "true"), arrayOf("still-signed-out", 1, 2, "login"),
            arrayOf("server-error", 0, 1, "other"), arrayOf("missing-callback", 0, 1, "login"),
            arrayOf("cached-guest", 0, 0, "false")
        )
    }
}
