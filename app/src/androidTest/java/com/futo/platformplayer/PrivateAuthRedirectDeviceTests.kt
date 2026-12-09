package com.futo.platformplayer

import androidx.test.platform.app.InstrumentationRegistry
import com.futo.platformplayer.api.media.platforms.js.*
import com.futo.platformplayer.api.media.platforms.js.internal.*
import com.futo.platformplayer.engine.V8Plugin
import com.futo.platformplayer.states.StateApp
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class PrivateAuthRedirectDeviceTests {
    private val first = "https://accounts.identity.example/start"
    private val second = "https://accounts.identity.example/step?ticket=private-ticket"
    private val issue = "https://accounts.video.example/issue?ticket=private-ticket"
    private val done = "https://www.video.example/done"
    private val identity = ".identity.example"
    private val video = ".video.example"
    @Before fun setup() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        StateApp.instance.setGlobalContext(context); StateApp.instance.initializeFiles()
    }
    private fun descriptor() = SourcePluginDescriptor(SourcePluginConfig(name="Private redirect test", packages=listOf("Http", "HttpImp"),
        allowUrls=listOf(identity, video, "attacker.example"), authentication=SourcePluginAuthConfig(loginUrl=first, cookieRefresh=mapOf(
            identity to SourcePluginAuthConfig.CookieRefresh(listOf("account"),listOf("renewable")),
            video to SourcePluginAuthConfig.CookieRefresh(listOf("account"),listOf("renewable"))
        ))), authEncrypted=SourceAuth(hashMapOf(identity to hashMapOf("account" to "same", "renewable" to "identity-old"),
            video to hashMapOf("account" to "same", "renewable" to "video-old")),
            headers=mapOf(identity to mapOf("Authorization" to "Bearer identity-private"), video to mapOf("Authorization" to "Bearer video-private"))).toEncrypted())
    private fun response(request: Request, code: Int=200, location: String?=null, vararg cookies: String): Response {
        val builder=Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("Fixture").body("private-response".toResponseBody())
        if(location!=null) builder.addHeader("Location",location)
        cookies.forEach { builder.addHeader("Set-Cookie",it) }
        return builder.build()
    }
    private fun options(required: Boolean=true) = AuthExchangeOptions(url=first,method="GET",authHeaders=false,followRedirects=true,
        headers=mapOf("Authorization" to "Basic public-app", "X-First-Origin" to "first", "User-Agent" to "Public fixture UA", "Accept" to "text/html", "Accept-Language" to "en"),
        requireCookieChanges=if(required) listOf(AuthRequiredCookie(video,"renewable")) else emptyList())
    private fun client(descriptor: SourcePluginDescriptor,http: OkHttpClient)=JSHttpClient(null,descriptor.getAuth(),config=descriptor.config,
        authDescriptor=descriptor,renewalClient=http)
    @Test fun bothBindingsKeepRedirectTicketsPrivateAndAtomicallyCommitVisitedDomains() {
        for(backend in listOf("http","httpimp")) {
            val descriptor=descriptor();val calls=AtomicInteger()
            val http=OkHttpClient.Builder().addInterceptor { chain ->
                val request=chain.request();calls.incrementAndGet()
                assertEquals("identity-old",descriptor.getAuth()!!.cookieMap!![identity]!!["renewable"])
                when(request.url.toString()) {
                    first -> {
                        assertEquals("Basic public-app",request.header("Authorization"))
                        assertFalse(request.header("Cookie")!!.contains("video-old"))
                        response(request,301,second,"transient=private-bridge; Domain=$identity; Path=/; Secure; HttpOnly",
                            "renewable=identity-new; Domain=$identity; Path=/; Secure; HttpOnly")
                    }
                    second -> {
                        assertTrue(request.header("Cookie")!!.contains("transient=private-bridge"))
                        assertTrue(request.header("Cookie")!!.contains("renewable=identity-new"))
                        response(request,302,issue)
                    }
                    issue -> {
                        assertNull(request.header("Authorization"));assertNull(request.header("X-First-Origin"))
                        assertEquals("Public fixture UA",request.header("User-Agent"));assertEquals("text/html",request.header("Accept"));assertEquals("en",request.header("Accept-Language"))
                        assertFalse(request.header("Cookie")!!.contains("identity-new"));assertFalse(request.header("Cookie")!!.contains("transient="))
                        response(request,303,done,"renewable=video-new; Domain=$video; Path=/; Secure; HttpOnly")
                    }
                    done -> {
                        assertTrue(request.header("Cookie")!!.contains("renewable=video-new"))
                        response(request)
                    }
                    else -> error("Unexpected private destination")
                }
            }.build()
            val client=client(descriptor,http)
            val script="""var source={};source.renewAuthentication=function(){var result=$backend.renewAuth({url:'$first',method:'GET',authHeaders:false,followRedirects:true,headers:{Authorization:'Basic public-app','X-First-Origin':'first','User-Agent':'Public fixture UA',Accept:'text/html','Accept-Language':'en'},requireCookieChanges:[{domain:'$video',name:'renewable'}]});globalThis.visible=JSON.stringify(result);return result;};"""
            val plugin=V8Plugin(InstrumentationRegistry.getInstrumentation().targetContext,descriptor.config,script,clientAuth=client)
            try {
                plugin.start();assertEquals(true,plugin.executeBoolean("bridge.renewAuth()"));assertEquals("true",plugin.executeString("visible"))
                assertEquals(4,calls.get())
                val stored=descriptor.getAuth()!!
                assertEquals("identity-new",stored.cookieMap!![identity]!!["renewable"])
                assertEquals("video-new",stored.cookieMap!![video]!!["renewable"])
                assertNull(stored.cookieMap!![identity]!!["transient"])
                assertEquals("Bearer video-private",client.beforeRequest(Request.Builder().url(done).build()).header("Authorization"))
                assertTrue(client.beforeRequest(Request.Builder().url(done).build()).header("Cookie")!!.contains("renewable=video-new"))
            } finally { plugin.stop() }
        }
    }
    @Test fun allowedUrlWithoutCredentialApprovalIsRejectedBeforeRedirectRequest() {
        val descriptor=descriptor();val before=descriptor.authEncrypted;val calls=AtomicInteger()
        val http=OkHttpClient.Builder().addInterceptor { chain -> calls.incrementAndGet();response(chain.request(),302,"https://attacker.example/ticket",
            "renewable=identity-new; Domain=$identity; Path=/; Secure; HttpOnly") }.build()
        assertFalse(client(descriptor,http).exchangeAuth(options()))
        assertEquals(1,calls.get());assertEquals(before,descriptor.authEncrypted)
    }
    @Test fun requiredCookieMustBeChangedAndActuallyIssuedBeforeAnyCommit() {
        for(value in listOf<String?>(null,"video-old")) {
            val descriptor=descriptor();val before=descriptor.authEncrypted
            val http=OkHttpClient.Builder().addInterceptor { chain ->
                if(chain.request().url.toString()==first) response(chain.request(),302,done,"renewable=identity-new; Domain=$identity; Path=/")
                else if(value==null) response(chain.request()) else response(chain.request(),200,null,"renewable=$value; Domain=$video; Path=/")
            }.build()
            assertFalse(client(descriptor,http).exchangeAuth(options()))
            assertEquals(before,descriptor.authEncrypted)
        }
    }
    @Test fun redirectsRespectRateLimitsLogoutAndHopBudgetWithoutPartialPersistence() {
        for(failure in listOf("rate","logout","loop")) {
            val descriptor=descriptor();val before=descriptor.getAuth();val calls=AtomicInteger()
            val http=OkHttpClient.Builder().addInterceptor { chain ->
                val n=calls.incrementAndGet()
                if(n==1) response(chain.request(),302,second,"renewable=identity-new; Domain=$identity; Path=/; Secure; HttpOnly")
                else when(failure) {
                    "rate" -> response(chain.request(),429).newBuilder().header("Retry-After","600").build()
                    "logout" -> { descriptor.updateAuth(null);response(chain.request(),200,null,"renewable=identity-new; Domain=$identity; Path=/") }
                    else -> response(chain.request(),302,second)
                }
            }.build()
            assertFalse(client(descriptor,http).exchangeAuth(options()))
            if(failure=="logout") assertNull(descriptor.getAuth()) else assertEquals(before,descriptor.getAuth())
            assertEquals(if(failure=="loop")9 else 2,calls.get())
        }
    }
    @Test fun invalidRedirectOriginsAndIdentityChangesNeverSendNextRequest() {
        for(target in listOf("http://accounts.video.example/issue", "https://accounts.video.example:444/issue", "https://user@accounts.video.example/issue", "https://accounts.video.example/issue#fragment")) {
            val descriptor=descriptor();val before=descriptor.authEncrypted;val calls=AtomicInteger()
            val http=OkHttpClient.Builder().addInterceptor { chain -> calls.incrementAndGet();response(chain.request(),302,target,
                "renewable=identity-new; Domain=$identity; Path=/") }.build()
            assertFalse(client(descriptor,http).exchangeAuth(options()));assertEquals(1,calls.get());assertEquals(before,descriptor.authEncrypted)
        }
        val descriptor=descriptor();val before=descriptor.authEncrypted;val calls=AtomicInteger()
        val http=OkHttpClient.Builder().addInterceptor { chain -> calls.incrementAndGet();response(chain.request(),302,done,
            "account=other; Domain=$identity; Path=/", "renewable=identity-new; Domain=$identity; Path=/") }.build()
        assertFalse(client(descriptor,http).exchangeAuth(options()));assertEquals(1,calls.get());assertEquals(before,descriptor.authEncrypted)
    }
    @Test fun deadlineExpiryAfterIntermediateResponseCannotCommitOrContinue() {
        val descriptor=descriptor();val before=descriptor.authEncrypted;val calls=AtomicInteger()
        lateinit var client: JSHttpClient
        val http=OkHttpClient.Builder().addInterceptor { chain ->
            calls.incrementAndGet()
            JSHttpClient::class.java.getDeclaredField("renewalDeadline").also { it.isAccessible=true }.setLong(client,System.nanoTime()-1)
            response(chain.request(),302,done,"renewable=identity-new; Domain=$identity; Path=/; Secure; HttpOnly")
        }.build()
        client=client(descriptor,http)
        assertFalse(client.exchangeAuth(options()));assertEquals(1,calls.get());assertEquals(before,descriptor.authEncrypted)
    }
    @Test fun redirectOptionIsGetOnlyAndDefaultsToNoFollowing() {
        val descriptor=descriptor();val calls=AtomicInteger()
        val http=OkHttpClient.Builder().addInterceptor { chain -> calls.incrementAndGet();response(chain.request(),302,done) }.build()
        assertFalse(client(descriptor,http).exchangeAuth(options().copy(method="POST")));assertEquals(0,calls.get())
        val second=descriptor()
        assertFalse(client(second,http).exchangeAuth(AuthExchangeOptions(url=first,method="GET",authHeaders=false)))
        assertEquals(1,calls.get())
    }

    @Test fun privateExchangeCanRecoverPreparation401ButNotRateLimit() {
        for(code in listOf(401,429)) {
            val descriptor=descriptor();val calls=AtomicInteger()
            val http=OkHttpClient.Builder().addInterceptor { chain ->
                if(calls.incrementAndGet()==1) response(chain.request(),code)
                else response(chain.request(),200,null,"renewable=video-new; Domain=$video; Path=/; Secure; HttpOnly")
            }.build()
            val client=client(descriptor,http)
            val result=client.renewAuth {
                client.requestAuthRenewal("GET",first,null,emptyMap(),true,false).close()
                client.exchangeAuth(options().copy(url=done))
            }
            assertEquals(code==401,result);assertEquals(if(code==401)2 else 1,calls.get())
        }
    }
}
