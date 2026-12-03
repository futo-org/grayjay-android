package com.futo.platformplayer

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.futo.platformplayer.api.media.platforms.js.SourceAuth
import com.futo.platformplayer.api.media.platforms.js.SourcePluginAuthConfig
import com.futo.platformplayer.api.media.platforms.js.SourcePluginConfig
import com.futo.platformplayer.api.media.platforms.js.SourcePluginDescriptor
import com.futo.platformplayer.api.media.platforms.js.internal.JSHttpClient
import com.futo.platformplayer.states.StateApp
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class AuthCookieRefreshDeviceTests {
    private val domain = ".authrefresh.example"
    private val url = "https://accounts.authrefresh.example/renew"
    private val rules = mapOf(domain to SourcePluginAuthConfig.CookieRefresh(listOf("identity"), listOf("renewable", "secondary")))
    private fun auth() = SourceAuth(hashMapOf(domain to hashMapOf("identity" to "account", "renewable" to "old")), mapOf(domain to mapOf("Authorization" to "same-header")))
    private fun config() = SourcePluginConfig(name = "Auth refresh test", allowUrls = listOf(domain), authentication = SourcePluginAuthConfig(
        loginUrl = url, cookieRefresh = rules))
    private fun descriptor() = SourcePluginDescriptor(config(), authEncrypted = auth().toEncrypted())
    private fun client(descriptor: SourcePluginDescriptor, http: OkHttpClient? = null) = JSHttpClient(null, descriptor.getAuth(), config = descriptor.config, authDescriptor = descriptor, renewalClient = http)
    private fun JSHttpClient.renewAuth(): Boolean = renewAuth {
        exchangeAuth(com.futo.platformplayer.api.media.platforms.js.internal.AuthExchangeOptions(url=url,body="platform-payload",authHeaders=false,headers=mapOf("Content-Type" to "application/json", "Origin" to "https://accounts.authrefresh.example")))
    }
    private fun response(request: Request, code: Int = 200, cookies: List<String> = listOf("renewable=new; Domain=$domain; Path=/; Secure; HttpOnly")): Response {
        val response = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("Fixture").body("".toResponseBody())
        cookies.forEach { response.addHeader("Set-Cookie", it) }
        return response.build()
    }
    private fun update(client: JSHttpClient, vararg cookies: String) = client.processRequest("POST", 200, Uri.parse(url), mapOf("Set-Cookie" to cookies.toList()))
    private fun outgoing(client: JSHttpClient) = client.beforeRequest(Request.Builder().url("https://www.authrefresh.example/player").build())
    @Before fun setup() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        StateApp.instance.setGlobalContext(instrumentation.targetContext)
        StateApp.instance.initializeFiles()
    }
    @Test fun hostRenewsUsingDeclaredHttpRequestWithoutBrowserOrPlayerAuthorization() {
        val descriptor = descriptor()
        val calls = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            calls.incrementAndGet()
            val request = chain.request()
            assertEquals("POST", request.method)
            assertEquals("application/json", request.header("Content-Type"))
            assertTrue(request.header("Cookie")!!.contains("identity=account"))
            assertNull(request.header("Authorization"))
            assertNull(request.header("x-goog-po-token"))
            val buffer = okio.Buffer(); request.body!!.writeTo(buffer)
            assertEquals("platform-payload", buffer.readUtf8())
            response(request)
        }.build()
        val client = client(descriptor, http)
        assertTrue(client.renewAuth())
        assertEquals(1, calls.get())
        assertEquals("new", descriptor.getAuth()!!.cookieMap!![domain]!!["renewable"])
        assertFalse(descriptor.authEncrypted!!.contains("renewable"))
        assertTrue(outgoing(client).header("Cookie")!!.contains("renewable=new"))
        assertEquals("same-header", outgoing(client).header("Authorization"))
    }
    private fun browserClient(descriptor: SourcePluginDescriptor, http: OkHttpClient,
                              snapshot: () -> SourceAuth?) = JSHttpClient(null, descriptor.getAuth(), config = descriptor.config,
        authDescriptor = descriptor, renewalClient = http,
        authCookieSource = com.futo.platformplayer.api.media.platforms.js.internal.AuthCookieSource { snapshot() })
    private fun browserAuth(value: String = "browser") = auth().also { it.cookieMap!![domain]!!["renewable"] = value }

    @Test fun browserCandidateCommitsOnlyAfterPrivateExchange() {
        val descriptor = descriptor()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            assertTrue(chain.request().header("Cookie")!!.contains("renewable=browser"))
            assertEquals("old", descriptor.getAuth()!!.cookieMap!![domain]!!["renewable"])
            response(chain.request(), cookies = emptyList())
        }.build()
        assertTrue(browserClient(descriptor, http) { browserAuth() }.renewAuth())
        val stored = descriptor.getAuth()!!
        assertEquals("browser", stored.cookieMap!![domain]!!["renewable"])
        assertEquals("account", stored.cookieMap!![domain]!!["identity"])
        assertEquals(auth().headers, stored.headers)
        assertTrue(stored.cookieSourceSeen.isNotEmpty())
    }
    @Test fun outdatedBrowser401RetriesNativeOnceAndCheckpointsRejectedSource() {
        val descriptor = descriptor(); val calls = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val call = calls.incrementAndGet()
            assertTrue(chain.request().header("Cookie")!!.contains(if (call == 1) "renewable=browser" else "renewable=old"))
            if (call == 1) response(chain.request(), 401, emptyList()) else response(chain.request())
        }.build()
        assertTrue(browserClient(descriptor, http) { browserAuth() }.renewAuth())
        assertEquals(2, calls.get())
        assertEquals("new", descriptor.getAuth()!!.cookieMap!![domain]!!["renewable"])
        assertTrue(descriptor.getAuth()!!.cookieSourceSeen.isNotEmpty())
    }
    @Test fun native401CanUseBrowserRotationObservedDuringRequest() {
        val descriptor = descriptor(); val calls = AtomicInteger()
        var snapshot = auth()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            if (calls.incrementAndGet() == 1) {
                assertTrue(chain.request().header("Cookie")!!.contains("renewable=old"))
                snapshot = browserAuth()
                response(chain.request(), 401, emptyList())
            } else {
                assertTrue(chain.request().header("Cookie")!!.contains("renewable=browser"))
                response(chain.request(), cookies = emptyList())
            }
        }.build()
        assertTrue(browserClient(descriptor, http) { snapshot }.renewAuth())
        assertEquals(2, calls.get())
    }
    @Test fun signedOutOrDifferentAccountBrowserNeverReplacesNative() {
        for (snapshot in listOf(SourceAuth(hashMapOf()), browserAuth().also { it.cookieMap!![domain]!!["identity"] = "other" })) {
            val descriptor = descriptor(); val calls = AtomicInteger()
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                calls.incrementAndGet()
                assertTrue(chain.request().header("Cookie")!!.contains("renewable=old"))
                response(chain.request())
            }.build()
            assertTrue(browserClient(descriptor, http) { snapshot }.renewAuth())
            assertEquals(1, calls.get())
        }
    }
    @Test fun browserRateLimitDoesNotRetryNativeOrCommitCandidate() {
        val descriptor = descriptor(); val calls = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            calls.incrementAndGet(); response(chain.request(), 429, emptyList())
        }.build()
        assertFalse(browserClient(descriptor, http) { browserAuth() }.renewAuth())
        assertEquals(1, calls.get())
        assertEquals("old", descriptor.getAuth()!!.cookieMap!![domain]!!["renewable"])
        assertTrue(descriptor.getAuth()!!.cookieSourceSeen.isEmpty())
    }
    @Test fun twoUnauthorizedAttemptsStopWithoutCommittingCandidate() {
        val descriptor = descriptor(); val calls = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            calls.incrementAndGet(); response(chain.request(), 401, emptyList())
        }.build()
        assertFalse(browserClient(descriptor, http) { browserAuth() }.renewAuth())
        assertEquals(2, calls.get())
        assertEquals(auth(), descriptor.getAuth())
    }
    @Test fun native401DoesNotRetryIdenticalBrowserCookies() {
        val descriptor = descriptor(); val calls = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            calls.incrementAndGet(); response(chain.request(), 401, emptyList())
        }.build()
        assertFalse(browserClient(descriptor, http) { auth() }.renewAuth())
        assertEquals(1, calls.get())
        assertEquals(auth(), descriptor.getAuth())
    }
    @Test fun browserUnauthorizedWithRetryAfterDoesNotFallback() {
        val descriptor = descriptor(); val calls = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            calls.incrementAndGet(); response(chain.request(), 401, emptyList()).newBuilder().header("Retry-After", "600").build()
        }.build()
        assertFalse(browserClient(descriptor, http) { browserAuth() }.renewAuth())
        assertEquals(1, calls.get())
        assertEquals(auth(), descriptor.getAuth())
    }

    @Test fun failedPreparationIsRolledBackIncludingNativeJar() {
        val descriptor = descriptor(); val calls = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            if (calls.incrementAndGet() == 1) response(chain.request(), cookies = listOf("secondary=pending; Domain=$domain; Path=/"))
            else response(chain.request(), 503, emptyList())
        }.build()
        val client = browserClient(descriptor, http) { browserAuth() }
        assertFalse(client.renewAuth {
            client.requestAuthRenewal("GET", url, null, emptyMap(), true, false).close()
            client.exchangeAuth(com.futo.platformplayer.api.media.platforms.js.internal.AuthExchangeOptions(url=url, body="payload", authHeaders=false))
        })
        assertEquals("old", descriptor.getAuth()!!.cookieMap!![domain]!!["renewable"])
        assertNull(descriptor.getAuth()!!.cookieMap!![domain]!!["secondary"])
        val cookie = outgoing(client).header("Cookie")!!
        assertTrue(cookie.contains("renewable=old")); assertFalse(cookie.contains("secondary="))
    }
    @Test fun browserCandidateLogoutRaceCannotCommitOrFallback() {
        val descriptor = descriptor(); val calls = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            calls.incrementAndGet(); descriptor.updateAuth(null); response(chain.request())
        }.build()
        assertFalse(browserClient(descriptor, http) { browserAuth() }.renewAuth())
        assertEquals(1, calls.get()); assertNull(descriptor.getAuth())
    }

    @Test fun nativePublicationReceivesOnlyCommittedSecureHttpOnlyMetadata() {
        val descriptor = descriptor()
        val published = mutableListOf<com.futo.platformplayer.api.media.platforms.js.internal.AuthCookieChange>()
        val source = object : com.futo.platformplayer.api.media.platforms.js.internal.AuthCookieSource {
            override fun readCookies(domains: Set<String>): SourceAuth? = null
            override fun applyCookies(config: SourcePluginConfig, login: SourceAuth, updated: SourceAuth,
                changes: List<com.futo.platformplayer.api.media.platforms.js.internal.AuthCookieChange>, isCurrent: () -> Boolean): Boolean {
                assertTrue(isCurrent())
                assertEquals("new", descriptor.getAuth()!!.cookieMap!![domain]!!["renewable"])
                published.addAll(changes)
                return true
            }
        }
        val http = OkHttpClient.Builder().addInterceptor { chain -> response(chain.request(), cookies = listOf(
            "renewable=new; Domain=$domain; Path=/; Secure; HttpOnly; Max-Age=600; SameSite=Lax",
            "secondary=javascript-readable; Domain=$domain; Path=/; Secure",
            "unrelated=secret; Domain=$domain; Path=/; Secure; HttpOnly")) }.build()
        val client = JSHttpClient(null, descriptor.getAuth(), config=descriptor.config, authDescriptor=descriptor,
            renewalClient=http, authCookieSource=source)
        assertTrue(client.renewAuth())
        assertEquals(1, published.size)
        val cookie = published.single()
        assertEquals("renewable", cookie.name); assertTrue(cookie.secure); assertTrue(cookie.httpOnly)
        assertEquals("Lax", cookie.sameSite)
        assertTrue(cookie.expiresAt!! > System.currentTimeMillis() + 590000)
    }
    @Test fun ordinaryPersistencePublishesDeletionButNeverUnsafeCookies() {
        val descriptor = descriptor()
        val published = mutableListOf<com.futo.platformplayer.api.media.platforms.js.internal.AuthCookieChange>()
        val source = object : com.futo.platformplayer.api.media.platforms.js.internal.AuthCookieSource {
            override fun readCookies(domains: Set<String>): SourceAuth? = null
            override fun applyCookies(config: SourcePluginConfig, login: SourceAuth, updated: SourceAuth,
                changes: List<com.futo.platformplayer.api.media.platforms.js.internal.AuthCookieChange>, isCurrent: () -> Boolean): Boolean {
                assertTrue(isCurrent()); published.addAll(changes); return true
            }
        }
        val client = JSHttpClient(null, descriptor.getAuth(), config=descriptor.config, authDescriptor=descriptor, authCookieSource=source)
        update(client, "renewable=; Domain=$domain; Path=/; Secure; HttpOnly; Max-Age=0",
            "secondary=unsafe; Domain=$domain; Path=/; HttpOnly")
        assertEquals(1, published.size)
        assertNull(published.single().value); assertEquals(0L, published.single().expiresAt)
        assertNull(descriptor.getAuth()!!.cookieMap!![domain]!!["renewable"])
    }
    @Test fun browserPublishingFailureCannotUndoNativeRenewal() {
        val descriptor = descriptor()
        val source = object : com.futo.platformplayer.api.media.platforms.js.internal.AuthCookieSource {
            override fun readCookies(domains: Set<String>): SourceAuth? = null
            override fun applyCookies(config: SourcePluginConfig, login: SourceAuth, updated: SourceAuth,
                changes: List<com.futo.platformplayer.api.media.platforms.js.internal.AuthCookieChange>, isCurrent: () -> Boolean): Boolean {
                throw IllegalStateException("Browser unavailable")
            }
        }
        val http = OkHttpClient.Builder().addInterceptor { response(it.request()) }.build()
        val client = JSHttpClient(null, descriptor.getAuth(), config=descriptor.config, authDescriptor=descriptor,
            renewalClient=http, authCookieSource=source)
        assertTrue(client.renewAuth())
        assertEquals("new", descriptor.getAuth()!!.cookieMap!![domain]!!["renewable"])
    }

    @Test fun webViewNativeCookiePublishingRequiresSameAccountAndKeepsHttpOnly() {
        org.junit.Assume.assumeTrue(androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.GET_COOKIE_INFO))
        val source = com.futo.platformplayer.api.media.platforms.js.internal.WebViewAuthCookieSource
        val cookieUrl = "https://${domain.trimStart('.')}/"
        fun seed(identity: String) {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val manager = android.webkit.CookieManager.getInstance()
                manager.setCookie(cookieUrl, "identity=$identity; Domain=$domain; Path=/; Secure; HttpOnly")
                manager.setCookie(cookieUrl, "renewable=old; Domain=$domain; Path=/; Secure; HttpOnly")
                manager.flush()
            }
        }
        val updated = browserAuth("published")
        val change = com.futo.platformplayer.api.media.platforms.js.internal.AuthCookieChange(domain, "renewable", "published", secure=true, httpOnly=true,
            expiresAt=System.currentTimeMillis()+600000, sameSite="Lax")
        try {
            seed("account")
            assertTrue(source.applyCookies(config(), auth(), updated, listOf(change)) { true })
            assertEquals("published", source.readCookies(setOf(domain))!!.cookieMap!![domain]!!["renewable"])
            val info = androidx.webkit.CookieManagerCompat.getCookieInfo(android.webkit.CookieManager.getInstance(), cookieUrl)
            val issued = info.mapNotNull { okhttp3.Cookie.parse(cookieUrl.toHttpUrl(), it) }.single { it.name == "renewable" }
            assertTrue(issued.secure); assertTrue(issued.httpOnly)
            seed("other")
            assertFalse(source.applyCookies(config(), auth(), updated, listOf(change)) { true })
            seed("")
            assertFalse(source.applyCookies(config(), auth(), updated, listOf(change)) { true })
            seed("account")
            assertFalse(source.applyCookies(config(), auth(), updated, listOf(change.copy(httpOnly=false))) { true })
            assertFalse(source.applyCookies(config(), auth(), updated, listOf(change)) { false })
            val deleted = auth().also { it.cookieMap!![domain]!!.remove("renewable") }
            assertTrue(source.applyCookies(config(), auth(), deleted, listOf(change.copy(value=null, expiresAt=0L))) { true })
            assertNull(source.readCookies(setOf(domain))!!.cookieMap!![domain]!!["renewable"])
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val manager = android.webkit.CookieManager.getInstance()
                manager.setCookie(cookieUrl, "identity=; Domain=$domain; Path=/; Secure; HttpOnly; Max-Age=0")
                manager.setCookie(cookieUrl, "renewable=; Domain=$domain; Path=/; Secure; HttpOnly; Max-Age=0")
                manager.flush()
            }
        }
    }

    @Test fun nativeCookieMetadataPreservesPlainHostOnlyAndDomainScope() {
        val source = com.futo.platformplayer.api.media.platforms.js.internal.WebViewAuthCookieSource
        assertEquals("accounts.scope.example", source.nativeCookieScope("accounts.scope.example", "LSID=synthetic; Domain=accounts.scope.example; Path=/; Secure; HttpOnly"))
        assertEquals(".scope.example", source.nativeCookieScope("accounts.scope.example", "SID=synthetic; Domain=.scope.example; Path=/; Secure; HttpOnly"))
        assertEquals("accounts.scope.example", source.nativeCookieScope("accounts.scope.example", "GAPS=synthetic; Path=/; Secure; HttpOnly"))
    }

    @Test fun webViewPublishingPreservesHostOnlyScopeIncludingHostPrefixedCookies() {
        org.junit.Assume.assumeTrue(androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.GET_COOKIE_INFO))
        val host = "accounts.hostscope.example"
        val root = ".hostscope.example"
        val cookieUrl = "https://$host/"
        val source = com.futo.platformplayer.api.media.platforms.js.internal.WebViewAuthCookieSource
        val rule = SourcePluginAuthConfig.CookieRefresh(listOf("identity"), listOf("__Host-GAPS", "renewable"))
        val hostConfig = SourcePluginConfig(name="Host-only cookie fixture", allowUrls=listOf(host),
            authentication=SourcePluginAuthConfig(loginUrl=cookieUrl,cookieRefresh=mapOf(host to rule)))
        val login = SourceAuth(hashMapOf(host to hashMapOf("identity" to "account", "__Host-GAPS" to "old", "renewable" to "old")))
        val updated = login.copy(cookieMap=hashMapOf(host to hashMapOf("identity" to "account", "__Host-GAPS" to "new", "renewable" to "new")))
        fun set(vararg cookies: String) = InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val manager = android.webkit.CookieManager.getInstance()
            cookies.forEach { manager.setCookie(cookieUrl,it) };manager.flush()
        }
        try {
            set("identity=account; Path=/; Secure; HttpOnly", "__Host-GAPS=old; Path=/; Secure; HttpOnly",
                "renewable=old; Path=/; Secure; HttpOnly", "unrelated=parent; Domain=$root; Path=/; Secure; HttpOnly")
            val changes = listOf("__Host-GAPS", "renewable").map {
                com.futo.platformplayer.api.media.platforms.js.internal.AuthCookieChange(host,it,"new",secure=true,httpOnly=true)
            }
            assertTrue(source.applyCookies(hostConfig,login,updated,changes) { true })
            val snapshot = source.readCookies(setOf(host,root))!!
            assertEquals("new",snapshot.cookieMap!![host]!!["__Host-GAPS"])
            assertEquals("new",snapshot.cookieMap!![host]!!["renewable"])
            assertNull(snapshot.cookieMap!![host]!!["unrelated"])
            assertEquals("parent",snapshot.cookieMap!![root]!!["unrelated"])
            val manager = android.webkit.CookieManager.getInstance()
            val written = androidx.webkit.CookieManagerCompat.getCookieInfo(manager,cookieUrl)
                .mapNotNull { raw -> okhttp3.Cookie.parse(cookieUrl.toHttpUrl(),raw)?.let { Pair(raw,it) } }.filter { it.second.name in rule.cookies }
            assertEquals(2,written.size)
            assertTrue("Synthetic issued cookie metadata: $written", written.all { (raw, cookie) ->
                source.nativeCookieScope(host,raw) == host && cookie.secure && cookie.httpOnly
            })
            val child = "https://child.$host/"
            assertFalse(androidx.webkit.CookieManagerCompat.getCookieInfo(manager,child)
                .mapNotNull { okhttp3.Cookie.parse(child.toHttpUrl(),it) }.any { it.name in rule.cookies })
            val deleted = updated.copy(cookieMap=hashMapOf(host to hashMapOf("identity" to "account")))
            assertTrue(source.applyCookies(hostConfig,login,deleted,changes.map { it.copy(value=null,expiresAt=0L) }) { true })
            assertNull(source.readCookies(setOf(host))!!.cookieMap!![host]!!["__Host-GAPS"])
            assertNull(source.readCookies(setOf(host))!!.cookieMap!![host]!!["renewable"])
        } finally {
            set("identity=; Path=/; Secure; HttpOnly; Max-Age=0", "__Host-GAPS=; Path=/; Secure; HttpOnly; Max-Age=0",
                "renewable=; Path=/; Secure; HttpOnly; Max-Age=0", "unrelated=; Domain=$root; Path=/; Secure; HttpOnly; Max-Age=0")
        }
    }

    @Test fun multipleResponseCookiesPersistAcrossReload() {
        val descriptor = descriptor()
        update(client(descriptor), "unrelated=temporary; Domain=$domain; Path=/", "renewable=http-new; Domain=$domain; Path=/; Secure; HttpOnly", "secondary=two; Domain=$domain; Path=/")
        val restored = Json.decodeFromString<SourcePluginDescriptor>(Json.encodeToString(descriptor))
        val request = outgoing(client(restored))
        assertTrue(request.header("Cookie")!!.contains("renewable=http-new"))
        assertEquals("two", restored.getAuth()!!.cookieMap!![domain]!!["secondary"])
        assertFalse(restored.getAuth()!!.cookieMap!![domain]!!.containsKey("unrelated"))
    }
    @Test fun synchronizingCaptchaOverlayCannotReplaceActiveRenewal() {
        val descriptor = descriptor()
        val calls = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            calls.incrementAndGet()
            response(chain.request())
        }.build()
        val captcha = com.futo.platformplayer.api.media.platforms.js.SourceCaptchaData(
            cookieMap = hashMapOf(domain to hashMapOf("renewable" to "different-captcha-cookie")))
        val client = JSHttpClient(null, descriptor.getAuth(), captcha, config = descriptor.config,
            authDescriptor = descriptor, renewalClient = http)
        assertTrue(client.renewAuth())
        assertEquals(1, calls.get())
        assertEquals("new", descriptor.getAuth()!!.cookieMap!![domain]!!["renewable"])
    }
    @Test fun renewalStartsFromCompleteSavedLoginWhenBrowserUnavailable() {
        val saved = auth().also { it.cookieMap!![domain]!!["secondaryLogin"] = "private-login-cookie" }
        val descriptor = SourcePluginDescriptor(config(), authEncrypted = saved.toEncrypted())
        val calls = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            calls.incrementAndGet()
            assertTrue(chain.request().header("Cookie")!!.contains("secondaryLogin=private-login-cookie"))
            response(chain.request())
        }.build()
        val source = com.futo.platformplayer.api.media.platforms.js.internal.AuthCookieSource {
            throw IllegalStateException("Browser cookie API unavailable")
        }
        val client = JSHttpClient(null, saved, config = descriptor.config, authDescriptor = descriptor,
            renewalClient = http, authCookieSource = source)
        update(client, "secondaryLogin=; Domain=$domain; Path=/; Max-Age=0")
        assertFalse(outgoing(client).header("Cookie")!!.contains("secondaryLogin="))
        assertTrue(client.renewAuth())
        assertEquals(1, calls.get())
    }
    @Test fun staleClientCannotRollBackOrResurrectCredentialsWithUnrelatedResponse() {
        val descriptor = descriptor()
        val current = client(descriptor); val stale = client(descriptor)
        update(current, "renewable=new; Domain=$domain; Path=/")
        update(stale, "unrelated=value; Domain=$domain; Path=/")
        assertTrue(outgoing(stale).header("Cookie")!!.contains("renewable=new"))
        update(current, "renewable=; Domain=$domain; Path=/; Max-Age=0")
        update(stale, "unrelated=another; Domain=$domain; Path=/")
        assertFalse(outgoing(stale).header("Cookie")!!.contains("renewable="))
        assertFalse(descriptor.getAuth()!!.cookieMap!![domain]!!.containsKey("renewable"))
    }
    @Test fun responseCannotSwitchAccountOrOverrideCookieScope() {
        val descriptor = descriptor(); val client = client(descriptor)
        update(client, "identity=other; Domain=$domain; Path=/", "renewable=other-token; Domain=$domain; Path=/")
        update(client, "renewable=host-only; Path=/", "renewable=path-only; Domain=$domain; Path=/api", "renewable=partitioned; Domain=$domain; Path=/; Secure; Partitioned")
        val request = outgoing(client)
        assertTrue(request.header("Cookie")!!.contains("identity=account"))
        assertTrue(request.header("Cookie")!!.contains("renewable=old"))
    }
    @Test fun logoutDuringHttpRenewalCannotResurrectCredentials() {
        val descriptor = descriptor()
        val http = OkHttpClient.Builder().addInterceptor { chain -> descriptor.updateAuth(null); response(chain.request()) }.build()
        assertFalse(client(descriptor, http).renewAuth())
        assertNull(descriptor.getAuth())
    }
    @Test fun retryAfterPersistsAndReloadCannotRepeatRateLimitedOperation() {
        val descriptor = descriptor(); val calls = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            calls.incrementAndGet()
            response(chain.request(), 429, emptyList()).newBuilder().header("Retry-After", "1200").build()
        }.build()
        assertFalse(client(descriptor, http).renewAuth())
        val restored = Json.decodeFromString<SourcePluginDescriptor>(Json.encodeToString(descriptor))
        assertTrue(restored.authRenewalNotBefore > System.currentTimeMillis() + 1190000)
        val next = client(restored, http)
        assertFalse(next.renewAuth()); assertEquals(1, calls.get())
        update(client(restored), "renewable=new; Domain=$domain; Path=/")
        assertFalse(next.renewAuth()); assertEquals(1, calls.get())
        assertTrue(outgoing(next).header("Cookie")!!.contains("renewable=new"))
    }
    @Test fun redirectOr200WithoutRenewedCredentialFailsWithoutRetryLoop() {
        for (code in listOf(200, 302)) {
            val descriptor = descriptor(); val calls = AtomicInteger()
            val http = OkHttpClient.Builder().addInterceptor { chain -> calls.incrementAndGet(); response(chain.request(), code, emptyList()) }.build()
            val client = client(descriptor, http)
            assertFalse(client.renewAuth()); assertFalse(client.renewAuth())
            assertEquals(1, calls.get())
        }
    }
    @Test fun webViewCookieSourcePreservesScopeAndReadsHttpOnlyWithoutScripts() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val manager = android.webkit.CookieManager.getInstance()
            manager.setCookie("https://accounts.authrefresh.example/", "identity=account; Domain=$domain; Path=/; HttpOnly")
            manager.setCookie("https://accounts.authrefresh.example/", "renewable=root; Domain=$domain; Path=/; Secure; HttpOnly")
            manager.setCookie("https://accounts.authrefresh.example/", "renewable=narrow; Domain=$domain; Path=/narrow; Secure; HttpOnly")
            manager.setCookie("https://accounts.authrefresh.example/", "hostOnly=private; Path=/; Secure; HttpOnly")
            manager.flush()
        }
        val source = com.futo.platformplayer.api.media.platforms.js.internal.WebViewAuthCookieSource
        val snapshot = source.readCookies(setOf(domain))!!
        assertEquals("account", snapshot.cookieMap!![domain]!!["identity"])
        assertEquals("root", snapshot.cookieMap[domain]!!["renewable"])
        assertFalse(snapshot.cookieMap[domain]!!.containsKey("hostOnly"))
    }

    @Test fun realV8CallbackUsesExistingHttpApiAndKeepsCredentialsPrivate() {
        val descriptor = descriptor(); val calls = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            calls.incrementAndGet()
            val request = chain.request()
            assertNull(request.header("Authorization"))
            assertTrue(request.header("Cookie")!!.contains("identity=account"))
            if (request.method == "GET") response(request, cookies = listOf("secondary=private-preparation-cookie; Domain=$domain; Path=/; Secure; HttpOnly"))
                .newBuilder().body("{\"challenge\":\"protocol-value\"}".toResponseBody()).build()
            else {
                assertTrue(request.header("Cookie")!!.contains("secondary=private-preparation-cookie"))
                val buffer = okio.Buffer(); request.body!!.writeTo(buffer)
                assertEquals("[null,\"protocol-value\",1]", buffer.readUtf8())
                response(request)
            }
        }.build()
        val authClient = client(descriptor, http)
        val config = SourcePluginConfig(name = "V8 renewal", allowUrls = listOf(domain), packages = listOf("Http", "HttpImp"), allowAllHttpHeaderAccess = true)
        val script = """
            var source = {};
            source.renewAuthentication = function() {
                const prep = http.GET('https://accounts.authrefresh.example/prepare', {}, true, false, {authHeaders:false});
                globalThis.visiblePreparation = JSON.stringify(prep.headers);
                const reply = httpimp.renewAuth({url:'https://accounts.authrefresh.example/renew',body:JSON.stringify([null,JSON.parse(prep.body).challenge,1]),headers:{'Content-Type':'application/json'},authHeaders:false});
                globalThis.visibleRenewal = JSON.stringify({value:reply,type:typeof reply});
                return reply;
            };
        """.trimIndent()
        val plugin = com.futo.platformplayer.engine.V8Plugin(InstrumentationRegistry.getInstrumentation().targetContext, config, script, clientAuth = authClient)
        try {
            plugin.start()
            assertEquals(true, plugin.executeBoolean("bridge.renewAuth()"))
            assertEquals(2, calls.get())
            val visible = plugin.executeString("JSON.stringify({prep:visiblePreparation,post:visibleRenewal,client:typeof bridge._clientAuth,cookies:typeof http.getCookies})")!!
            assertFalse(visible.contains("set-cookie", true)); assertFalse(visible.contains("private-preparation-cookie")); assertFalse(visible.contains("same-header"))
            assertEquals("new", descriptor.getAuth()!!.cookieMap!![domain]!!["renewable"])
            assertTrue(descriptor.authRenewalNotBefore > System.currentTimeMillis())
            assertEquals(false, plugin.executeBoolean("bridge.renewAuth()"))
            assertEquals(2, calls.get())
        } finally { plugin.stop() }
    }

    @Test fun bundledYouTubeCallbackRunsThroughRealV8PrivateExchange() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fullScript = context.assets.open("sources/youtube/YoutubeScript.js").bufferedReader().use { it.readText() }
        val marker = "source.renewAuthentication = function()"
        assertTrue(fullScript.lastIndexOf(marker) > 0)
        val start = fullScript.indexOf(marker)
        val callback = fullScript.substring(start, fullScript.indexOf("source.homeInitialData", start))
        val policy = SourcePluginAuthConfig.CookieRefresh(listOf("SID", "SAPISID", "__Secure-1PSID", "__Secure-3PSID"), listOf("__Secure-1PSIDTS", "SIDCC"))
        for (rotationStatus in listOf(200, 401, 429)) {
            val config = SourcePluginConfig(name = "YouTube callback fixture", allowUrls = listOf(".youtube.com"), packages = listOf("Http"),
                authentication = SourcePluginAuthConfig(loginUrl = "https://accounts.youtube.com/", cookieRefresh = mapOf(".youtube.com" to policy)))
            val cookies = hashMapOf<String, String>()
            policy.identityCookies.forEach { cookies[it] = "private-$it" }
            cookies["__Secure-1PSIDTS"] = "private-old"
            val descriptor = SourcePluginDescriptor(config, authEncrypted = SourceAuth(hashMapOf(".youtube.com" to cookies), mapOf(".youtube.com" to mapOf("Authorization" to "private-player-header"))).toEncrypted())
            val calls = AtomicInteger()
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                calls.incrementAndGet()
                val request = chain.request()
                assertNull(request.header("Authorization"))
                assertTrue(request.header("Cookie")!!.contains("SID=private-SID"))
                if (request.method == "GET") {
                    assertEquals("/RotateCookiesPage", request.url.encodedPath)
                    response(request, 200, emptyList()).newBuilder()
                        .body("init(\"-9223372036854775807\",0,1,0,600)".toResponseBody()).build()
                } else {
                    assertEquals("POST", request.method)
                    assertEquals("/RotateCookies", request.url.encodedPath)
                    val buffer = okio.Buffer(); request.body!!.writeTo(buffer)
                    assertEquals("[null,\"-9223372036854775807\",1]", buffer.readUtf8())
                    response(request, rotationStatus, listOf("__Secure-1PSIDTS=private-renewed; Domain=.youtube.com; Path=/; Secure; HttpOnly"))
                }
            }.build()
            val authClient = client(descriptor, http)
            val plugin = com.futo.platformplayer.engine.V8Plugin(context, config, "var source = {};\n" + callback, clientAuth = authClient)
            try {
                plugin.start()
                assertEquals(rotationStatus == 200, plugin.executeBoolean("bridge.renewAuth()"))
                assertEquals(2, calls.get())
                assertEquals(if (rotationStatus == 200) "private-renewed" else "private-old", descriptor.getAuth()!!.cookieMap!![".youtube.com"]!!["__Secure-1PSIDTS"])
                assertEquals("private-player-header", descriptor.getAuth()!!.headers[".youtube.com"]!!["Authorization"])
            } finally { plugin.stop() }
        }
    }

    @Test fun missingOrNonFunctionCallbackLeavesAuthenticationAndBackoffUntouched() {
        val reads = AtomicInteger()
        for (definition in listOf("", "source.renewAuthentication = undefined;", "source.renewAuthentication = null;", "source.renewAuthentication = false;", "source.renewAuthentication = {};")) {
            val descriptor = descriptor()
            val encrypted = descriptor.authEncrypted
            val backoff = descriptor.authRenewalNotBefore
            val http = OkHttpClient.Builder().addInterceptor { error("Unexpected renewal request") }.build()
            val client = JSHttpClient(null, descriptor.getAuth(), config = descriptor.config, authDescriptor = descriptor,
                renewalClient = http, authCookieSource = com.futo.platformplayer.api.media.platforms.js.internal.AuthCookieSource { reads.incrementAndGet(); null })
            val config = SourcePluginConfig(name = "Optional renewal", packages = listOf("Http"), allowUrls = listOf(domain))
            val plugin = com.futo.platformplayer.engine.V8Plugin(InstrumentationRegistry.getInstrumentation().targetContext, config, "var source = {};\n" + definition, clientAuth = client)
            try {
                plugin.start()
                assertEquals(false, plugin.executeBoolean("bridge.renewAuth()"))
                assertEquals(true, plugin.executeBoolean("bridge.isLoggedIn()"))
                assertEquals(encrypted, descriptor.authEncrypted)
                assertEquals(backoff, descriptor.authRenewalNotBefore)
                assertEquals(0, reads.get())
                assertFalse(client.isAuthRenewalActive)
            } finally { plugin.stop() }
        }
    }

    @Test fun ordinaryImpersonatedResponsesCannotExposeAuthCookiesWithFullHeaderAccessEnabled() {
        val descriptor = descriptor()
        val config = SourcePluginConfig(name = "Header filtering", packages = listOf("HttpImp"), allowAllHttpHeaderAccess = true)
        val plugin = com.futo.platformplayer.engine.V8Plugin(InstrumentationRegistry.getInstrumentation().targetContext, config, "", clientAuth = client(descriptor))
        val pack = plugin.getPackageByVariableName("httpimp") as com.futo.platformplayer.engine.packages.PackageHttpImp
        val response = com.curlbind.Libcurl.Response(200, url, "{}".toByteArray(), mapOf("Set-Cookie" to listOf("renewable=private; HttpOnly; Secure; Path=/", "public=visible; Path=/"), "Content-Type" to listOf("application/json")))
        for (authenticated in listOf(true, false)) {
            val wrapper = pack.getDefaultClient(authenticated)
            val method = wrapper.javaClass.declaredMethods.single { it.name == "responseToBridge" }
            method.isAccessible = true
            val stringType = method.parameterTypes[1].enumConstants.first { it.toString() == "STRING" }
            val visible = method.invoke(wrapper, response, stringType) as com.futo.platformplayer.engine.packages.PackageHttpImp.IBridgeHttpResponse
            if (authenticated) assertFalse(visible.headers!!.keys.any { it.equals("set-cookie", true) })
            else assertEquals(listOf("public=visible; Path=/"), visible.headers!!["set-cookie"])
        }
    }

}
