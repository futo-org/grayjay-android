package com.futo.platformplayer

import androidx.test.platform.app.InstrumentationRegistry
import com.futo.platformplayer.api.media.platforms.js.SourceAuth
import com.futo.platformplayer.api.media.platforms.js.SourcePluginAuthConfig
import com.futo.platformplayer.api.media.platforms.js.SourcePluginConfig
import com.futo.platformplayer.api.media.platforms.js.SourcePluginDescriptor
import com.futo.platformplayer.api.media.platforms.js.internal.AuthApplyTo
import com.futo.platformplayer.api.media.platforms.js.internal.AuthExchangeOptions
import com.futo.platformplayer.api.media.platforms.js.internal.AuthExchangeStore
import com.futo.platformplayer.api.media.platforms.js.internal.JSHttpClient
import com.futo.platformplayer.engine.V8Plugin
import com.futo.platformplayer.states.StateApp
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class AuthExchangeFormDeviceTests {
    private val cookieDomain = ".tokens.example"
    private val apiDomain = "api.tokens.example"
    private val tokenUrl = "https://oauth.tokens.example/v2/token"
    private val refreshCookie = "refresh_token_v2"

    @Before fun setup() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        StateApp.instance.setGlobalContext(context); StateApp.instance.initializeFiles()
    }

    private fun descriptor() = SourcePluginDescriptor(SourcePluginConfig(name = "Form exchange test", packages = listOf("Http"),
        allowUrls = listOf(cookieDomain), authentication = SourcePluginAuthConfig(loginUrl = "https://www.tokens.example/signin",
            credentials = mapOf(
                "refreshToken" to SourcePluginAuthConfig.CredentialBinding(kind = "cookie", domain = cookieDomain, name = refreshCookie, exchangeUrls = listOf(tokenUrl)),
                "authorization" to SourcePluginAuthConfig.CredentialBinding(kind = "header", domain = apiDomain, name = "Authorization", exchangeUrls = listOf(tokenUrl))
            ))),
        authEncrypted = SourceAuth(hashMapOf(cookieDomain to hashMapOf("access_token_v2" to "old-access", refreshCookie to "old refresh&token=x")),
            headers = mapOf(apiDomain to mapOf("Authorization" to "Bearer old-access"))).toEncrypted())

    private fun client(descriptor: SourcePluginDescriptor, http: OkHttpClient) =
        JSHttpClient(null, descriptor.getAuth(), config = descriptor.config, authDescriptor = descriptor, renewalClient = http)

    private fun tokenResponse(request: Request) = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("Fixture")
        .body("""{"access_token":"new-access","expires_in":36000,"refresh_token":"new-refresh"}""".toResponseBody()).build()

    private fun form(): Map<String, String> = linkedMapOf("client_id" to "public client", "grant_type" to "refresh_token", "refresh_token" to "{{credential:refreshToken}}")

    private fun store() = mapOf(
        "authorization" to AuthExchangeStore(fromJson = listOf("access_token"), prefix = "Bearer ", required = true, applyTo = AuthApplyTo("Authorization", apiDomain)),
        "refreshToken" to AuthExchangeStore(fromJson = listOf("refresh_token"))
    )

    @Test fun formFieldsAreEncodedAndRotatedTokensAreStored() {
        val descriptor = descriptor()
        val calls = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request(); calls.incrementAndGet()
            assertEquals(tokenUrl, request.url.toString())
            assertEquals("application/x-www-form-urlencoded", request.header("Content-Type"))
            val buffer = okio.Buffer(); request.body!!.writeTo(buffer)
            assertEquals("client_id=public+client&grant_type=refresh_token&refresh_token=old+refresh%26token%3Dx", buffer.readUtf8())
            tokenResponse(request)
        }.build()
        val client = client(descriptor, http)
        assertTrue(client.renewAuth { client.exchangeAuth(AuthExchangeOptions(url = tokenUrl, authHeaders = false, form = form(), store = store())) })
        assertEquals(1, calls.get())
        val auth = descriptor.getAuth()!!
        assertEquals("Bearer new-access", auth.headers[apiDomain]!!["Authorization"])
        assertEquals("new-refresh", auth.cookieMap!![cookieDomain]!![refreshCookie])
    }

    @Test fun formCannotBeCombinedWithAnotherBody() {
        val descriptor = descriptor()
        val calls = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain -> calls.incrementAndGet(); tokenResponse(chain.request()) }.build()
        val client = client(descriptor, http)
        assertFalse(client.renewAuth { client.exchangeAuth(AuthExchangeOptions(url = tokenUrl, authHeaders = false, form = form(), body = "raw", store = store())) })
        assertEquals(0, calls.get())
        assertEquals("old refresh&token=x", descriptor.getAuth()!!.cookieMap!![cookieDomain]!![refreshCookie])
    }

    @Test fun pluginCallbackSendsFormThroughRealV8() {
        val descriptor = descriptor()
        val calls = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request(); calls.incrementAndGet()
            val buffer = okio.Buffer(); request.body!!.writeTo(buffer)
            assertEquals("client_id=public+client&grant_type=refresh_token&refresh_token=old+refresh%26token%3Dx", buffer.readUtf8())
            tokenResponse(request)
        }.build()
        val client = client(descriptor, http)
        val script = """var source={};source.renewAuthentication=function(){return http.renewAuth({url:'$tokenUrl',authHeaders:false,
            form:{client_id:'public client',grant_type:'refresh_token',refresh_token:'{{credential:refreshToken}}'},
            store:{authorization:{fromJson:['access_token'],prefix:'Bearer ',required:true,applyTo:{header:'Authorization',domain:'$apiDomain'}},
                refreshToken:{fromJson:['refresh_token']}}});};"""
        val plugin = V8Plugin(InstrumentationRegistry.getInstrumentation().targetContext, descriptor.config, script, clientAuth = client)
        try {
            plugin.start()
            assertEquals(true, plugin.executeBoolean("bridge.renewAuth()"))
            assertEquals(1, calls.get())
            assertEquals("Bearer new-access", descriptor.getAuth()!!.headers[apiDomain]!!["Authorization"])
        } finally {
            plugin.stop()
        }
    }
}
