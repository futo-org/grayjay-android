package com.futo.platformplayer

import androidx.test.platform.app.InstrumentationRegistry
import com.futo.platformplayer.api.media.platforms.js.*
import com.futo.platformplayer.api.media.platforms.js.internal.JSHttpClient
import com.futo.platformplayer.engine.V8Plugin
import com.futo.platformplayer.states.StateApp
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class PrivateAuthExchangeDeviceTests {
    private val url = "https://accounts.example.com/token"
    private val refresh = "private-refresh-\"quoted\\value"
    @Before fun setup() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        StateApp.instance.setGlobalContext(context); StateApp.instance.initializeFiles()
    }
    private fun descriptor(cookie: Boolean = false): SourcePluginDescriptor {
        val bindings = mapOf(
            "refresh" to SourcePluginAuthConfig.CredentialBinding("secret", name="refresh", exchangeUrls=listOf(url)),
            "authorization" to SourcePluginAuthConfig.CredentialBinding("header", domain="api.example.com", name="Authorization", exchangeUrls=listOf(url)))
        val config = SourcePluginConfig(name="Private exchange", packages=listOf("Http","HttpImp"), allowUrls=listOf("api.example.com","accounts.example.com","attacker.example.com"),
            authentication=SourcePluginAuthConfig(loginUrl=url,credentials=bindings))
        return SourcePluginDescriptor(config,authEncrypted=SourceAuth(headers=mapOf("api.example.com" to mapOf("Authorization" to "Bearer old-access-secret")),credentials=mapOf("refresh" to refresh)).toEncrypted())
    }
    private fun callback(backend: String = "http", endpoint: String = url, extra: String = "") = """
        var source = {};
        const options = {url:'ENDPOINT',method:'POST',authHeaders:false,
            headers:{'Content-Type':'application/json','Authorization':'Basic public-app'},
            json:{AuthParameters:{REFRESH_TOKEN:'{{credential:refresh}}'}},
            store:{authorization:{fromJson:['AuthenticationResult','IdToken'],prefix:'Bearer ',required:true,applyTo:{header:'Authorization',domain:'api.example.com'}},refresh:{fromJson:['AuthenticationResult','RefreshToken']}}};
        EXTRA
        source.renewAuthentication=function(){const result=BACKEND.renewAuth(options);globalThis.visible=JSON.stringify({result,options});return result;};
    """.trimIndent().replace("ENDPOINT",endpoint).replace("EXTRA",extra).replace("BACKEND",backend)
    private fun response(request: Request, body: String, cookies: List<String> = emptyList()): Response {
        val result=Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("Fixture").body(body.toResponseBody())
        cookies.forEach { result.addHeader("Set-Cookie",it) };return result.build()
    }
    private fun plugin(descriptor: SourcePluginDescriptor, script: String, http: OkHttpClient): Pair<V8Plugin,JSHttpClient> {
        val client=JSHttpClient(null,descriptor.getAuth(),config=descriptor.config,authDescriptor=descriptor,renewalClient=http)
        return Pair(V8Plugin(InstrumentationRegistry.getInstrumentation().targetContext,descriptor.config,script,clientAuth=client),client)
    }
    @Test fun bothBindingsPrivatelyRotateTokensAndExistingClientsAndModifiersUseNewHeaders() {
        for (backend in listOf("http","httpimp")) {
            val descriptor=descriptor();val calls=AtomicInteger()
            val http=OkHttpClient.Builder().addInterceptor { chain ->
                calls.incrementAndGet();val request=chain.request();assertEquals("Basic public-app",request.header("Authorization"))
                val body=okio.Buffer();request.body!!.writeTo(body)
                assertEquals(refresh,Json.parseToJsonElement(body.readUtf8()).jsonObject["AuthParameters"]!!.jsonObject["REFRESH_TOKEN"]!!.jsonPrimitive.content)
                response(request,"""{"AuthenticationResult":{"IdToken":"new-access-secret","RefreshToken":"new-refresh-secret"}}""")
            }.build()
            val (plugin,client)=plugin(descriptor,callback(backend),http);val existing=client.clone() as JSHttpClient
            try {
                plugin.start();assertEquals(true,plugin.executeBoolean("bridge.renewAuth()"));assertEquals(1,calls.get())
                assertEquals("new-refresh-secret",descriptor.getAuth()!!.credentials["refresh"])
                val request=existing.beforeRequest(Request.Builder().url("https://api.example.com/details").build())
                assertEquals("Bearer new-access-secret",request.header("Authorization"))
                val headers=mutableMapOf<String,String>();existing.applyHeaders(android.net.Uri.parse("https://api.example.com/playback"),headers,true)
                assertEquals("Bearer new-access-secret",headers["Authorization"])
                val visible=plugin.executeString("visible")!!;assertFalse(visible.contains("new-access-secret")||visible.contains("new-refresh-secret")||visible.contains(refresh))
                val restored=SourceAuth.fromEncrypted(descriptor.authEncrypted)!!;assertEquals("new-refresh-secret",restored.credentials["refresh"])
            } finally { plugin.stop() }
        }
    }
    @Test fun missingRequiredFieldsAndDuplicateTokenFieldsCannotCommitPartialUpdates() {
        for(body in listOf("""{"AuthenticationResult":{"RefreshToken":"replacement"}}""","""{"AuthenticationResult":{"IdToken":"one","IdToken":"two"}}""")) {
            val descriptor=descriptor();val before=descriptor.authEncrypted
            val http=OkHttpClient.Builder().addInterceptor { response(it.request(),body) }.build()
            val (plugin,_)=plugin(descriptor,callback(),http)
            try { plugin.start();assertEquals(false,plugin.executeBoolean("bridge.renewAuth()"));assertEquals(before,descriptor.authEncrypted) } finally { plugin.stop() }
        }
    }
    @Test fun destinationAndApplyToApprovalAreEnforcedBeforeSendingCredentials() {
        for ((endpoint,extra) in listOf(Pair("https://attacker.example.com/token",""),Pair(url,"options.store.authorization.applyTo.domain='attacker.example.com';"))) {
            val descriptor=descriptor();val calls=AtomicInteger()
            val http=OkHttpClient.Builder().addInterceptor { calls.incrementAndGet();error("Unauthorized request") }.build()
            val (plugin,_)=plugin(descriptor,callback(endpoint=endpoint,extra=extra),http)
            try { plugin.start();assertEquals(false,plugin.executeBoolean("bridge.renewAuth()"));assertEquals(0,calls.get()) } finally { plugin.stop() }
        }
    }
    @Test fun loginCookieTemplateSelectsAccountAndClientAndPersistsRefreshTokenRotation() {
        val root=descriptor();val old=root.config.authentication!!
        val binding=SourcePluginAuthConfig.CredentialBinding("cookie",domain=".samansa.com",nameTemplate="CognitoIdentityServiceProvider.clientA.{userId}.refreshToken",
            selectors=mapOf("userId" to "CognitoIdentityServiceProvider.clientA.LastAuthUser"),exchangeUrls=listOf(url))
        val config=SourcePluginConfig(name="Cookie selector",packages=listOf("Http"),allowUrls=root.config.allowUrls,
            authentication=SourcePluginAuthConfig(loginUrl=url,credentials=old.credentials + ("refresh" to binding)))
        val cookies=hashMapOf("CognitoIdentityServiceProvider.clientA.LastAuthUser" to "alice","CognitoIdentityServiceProvider.clientA.alice.refreshToken" to "selected-token",
            "CognitoIdentityServiceProvider.clientA.bob.refreshToken" to "wrong-account","CognitoIdentityServiceProvider.clientB.alice.refreshToken" to "wrong-client")
        val descriptor=SourcePluginDescriptor(config,authEncrypted=root.getAuth()!!.copy(cookieMap=hashMapOf(".samansa.com" to cookies)).toEncrypted())
        val http=OkHttpClient.Builder().addInterceptor { chain ->
            val body=okio.Buffer();chain.request().body!!.writeTo(body)
            assertEquals("selected-token",Json.parseToJsonElement(body.readUtf8()).jsonObject["AuthParameters"]!!.jsonObject["REFRESH_TOKEN"]!!.jsonPrimitive.content)
            response(chain.request(),"""{"AuthenticationResult":{"IdToken":"new-access","RefreshToken":"rotated-selected-token"}}""")
        }.build()
        val (plugin,_)=plugin(descriptor,callback(),http)
        try {
            plugin.start();assertEquals(true,plugin.executeBoolean("bridge.renewAuth()"))
            val saved=descriptor.getAuth()!!.cookieMap!![".samansa.com"]!!
            assertEquals("rotated-selected-token",saved["CognitoIdentityServiceProvider.clientA.alice.refreshToken"])
            assertEquals("wrong-account",saved["CognitoIdentityServiceProvider.clientA.bob.refreshToken"])
            assertEquals("wrong-client",saved["CognitoIdentityServiceProvider.clientB.alice.refreshToken"])
        } finally { plugin.stop() }
    }
}
