package com.futo.platformplayer

import androidx.test.platform.app.InstrumentationRegistry
import com.caoccao.javet.values.primitive.V8ValueString
import com.futo.platformplayer.api.media.platforms.js.SourcePluginConfig
import com.futo.platformplayer.engine.V8Plugin
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class YouTubeUmpReloadDeviceTests(private val mode: String) {
    @Test fun reloadRetainsTheSelectedAuthenticationAndForwardsTheProtocolToken() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val script = context.assets.open("sources/youtube/YoutubeScript.js").bufferedReader().use { it.readText() }
        val helperStart = script.indexOf("function readProtoFields(")
        val helperEnd = script.indexOf("function readHarborFeed(", helperStart)
        val callbackStart = script.indexOf("umpSource.getReloadedSource = async")
        val callbackEnd = script.indexOf("\n\tif (!isLive)", callbackStart)
        check(helperStart >= 0 && helperEnd > helperStart && callbackStart >= 0 && callbackEnd > callbackStart)
        val base64Start = script.lastIndexOf("var REGEX_SPACE_CHARACTERS =")
        val atobStart = script.indexOf("var atob = function", base64Start)
        val base64End = script.indexOf("\n};", atobStart) + 3
        check(base64Start >= 0 && atobStart > base64Start && base64End > atobStart)
        val code = """
            (async () => {
                class ScriptException extends Error {}
                class TextDecoder { decode(bytes) { return String.fromCharCode(...bytes); } }
                class UMPSource {}
                const mode = ${JSONObject.quote(mode)};
                const usedLogin = mode === 'authenticated';
                const parentUrl = 'https://www.youtube.com/watch?v=abcdefghijk';
                const umpSource = {};
                const state = {calls:0, fallbackCalls:0};
                const source = {getContentDetails: async (...args) => {
                    state.calls++; state.auth = args[1]; state.simplify = args[2]; state.forceUmp = args[3];
                    state.url = args[0]; state.token = args[4]?.reloadPlaybackContext?.reloadPlaybackParams?.token;
                    if(mode === 'failure') throw new ScriptException('unavailable');
                    return {video:{videoSources: mode === 'other-source' ? [{}] : [new UMPSource()]}};
                }};
                ${script.substring(base64Start, base64End)}
                ${script.substring(helperStart, helperEnd)}
                ${script.substring(callbackStart, callbackEnd)}
                const token = 'opaque+/=~token';
                const tokenBytes = Array.from(token, c => c.charCodeAt(0));
                const params = [10, tokenBytes.length, ...tokenBytes];
                let bytes = [10, params.length, ...params];
                if(mode === 'invalid') bytes = [10, 100];
                try {
                    const result = await umpSource.getReloadedSource(mode === 'empty' ? '' : btoa(String.fromCharCode(...bytes)));
                    state.returnedUmp = result instanceof UMPSource; state.returnedNull = result === null;
                } catch(error) { state.failed = true; state.error = String(error); }
                return JSON.stringify(state);
            })()
        """.trimIndent()
        val plugin = V8Plugin(context, SourcePluginConfig(name = "YouTube UMP reload fixture"), "")
        try {
            plugin.start()
            val result = (plugin.execute(code) as V8ValueString).use { JSONObject(it.value) }
            assertEquals(0, result.getInt("fallbackCalls"))
            assertEquals(result.toString(), if (mode == "invalid") 0 else 1, result.getInt("calls"))
            if (mode == "invalid" || mode == "failure") assertTrue(result.getBoolean("failed"))
            if (mode != "invalid") {
                assertEquals(mode == "authenticated", result.getBoolean("auth"))
                assertFalse(result.getBoolean("simplify")); assertTrue(result.getBoolean("forceUmp"))
                assertEquals("https://www.youtube.com/watch?v=abcdefghijk", result.getString("url"))
                if (mode == "empty") assertFalse(result.has("token")) else assertEquals("opaque+/=~token", result.getString("token"))
            }
            if (mode == "other-source") assertTrue(result.getBoolean("returnedNull"))
            if (mode in listOf("anonymous", "authenticated", "empty")) assertTrue(result.getBoolean("returnedUmp"))
        } finally { plugin.stop() }
    }
    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Array<Any>> = listOf("anonymous", "authenticated", "empty", "invalid", "failure", "other-source").map { arrayOf(it) }
    }
}
