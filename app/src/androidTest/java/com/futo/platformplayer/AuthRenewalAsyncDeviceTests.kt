package com.futo.platformplayer

import androidx.test.platform.app.InstrumentationRegistry
import com.futo.platformplayer.api.media.platforms.js.SourceAuth
import com.futo.platformplayer.api.media.platforms.js.SourcePluginAuthConfig
import com.futo.platformplayer.api.media.platforms.js.SourcePluginConfig
import com.futo.platformplayer.api.media.platforms.js.SourcePluginDescriptor
import com.futo.platformplayer.api.media.platforms.js.internal.JSHttpClient
import com.futo.platformplayer.engine.V8Plugin
import com.futo.platformplayer.states.StateApp
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(Parameterized::class)
class AuthRenewalAsyncDeviceTests(private val api: String, private val bytes: Boolean) {
    @Test(timeout = 20000)
    fun ordinaryAsyncRequestOverlapsSynchronousRenewalIndependently() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        StateApp.instance.setGlobalContext(context)
        StateApp.instance.initializeFiles()
        val domain = ".authrefresh.example"
        val url = "https://accounts.authrefresh.example/renew"
        val config = SourcePluginConfig(name = "Async renewal", packages = listOf("Http", "HttpImp"),
            allowUrls = listOf(domain, "127.0.0.1"), allowAllHttpHeaderAccess = true,
            authentication = SourcePluginAuthConfig(loginUrl = url, cookieRefresh = mapOf(domain to
                SourcePluginAuthConfig.CookieRefresh(listOf("identity"), listOf("renewable")))))
        val auth = SourceAuth(hashMapOf(domain to hashMapOf("identity" to "account", "renewable" to "old"),
            "127.0.0.1" to hashMapOf("session" to "ordinary-cookie")),
            mapOf(domain to mapOf("Authorization" to "private-player-header"),
                "127.0.0.1" to mapOf("Authorization" to "private-ordinary-header")))
        val descriptor = SourcePluginDescriptor(config, authEncrypted = auth.toEncrypted())
        val calls = AtomicInteger()
        val arrived = CountDownLatch(1)
        val workers = Executors.newSingleThreadExecutor()
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 7000
            val served = workers.submit {
                server.accept().use { socket ->
                    socket.soTimeout = 7000
                    val reader = socket.getInputStream().bufferedReader()
                    val request = mutableListOf<String>()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        request.add(line)
                    }
                    arrived.countDown()
                    assertFalse(request.any { it.startsWith("Authorization:", true) })
                    assertTrue(request.joinToString("\n").contains("session=ordinary-cookie"))
                    socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nContent-Type: text/plain\r\n" +
                        "X-Private: private-response\r\nSet-Cookie: hidden=private-response; Path=/\r\nConnection: close\r\n\r\nOK").toByteArray())
                }
            }
            val renewalHttp = OkHttpClient.Builder().addInterceptor { chain ->
                calls.incrementAndGet()
                assertTrue("Ordinary async HTTP must use its own transport during renewal", arrived.await(5, TimeUnit.SECONDS))
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("Fixture")
                    .addHeader("Set-Cookie", "renewable=new; Domain=$domain; Path=/; Secure; HttpOnly")
                    .body("".toResponseBody()).build()
            }.build()
            val client = JSHttpClient(null, auth, config = config, authDescriptor = descriptor, renewalClient = renewalHttp)
            val script = """
                var source = {};
                source.renewAuthentication = function() {
                    globalThis.ordinary = $api.getDefaultClient(true).GETAsync('http://127.0.0.1:${server.localPort}/ordinary', {}, $bytes, {authHeaders:false});
                    return http.renewAuth({url:'$url',body:'',authHeaders:false});
                };
            """.trimIndent()
            val plugin = V8Plugin(context, config, script, clientAuth = client)
            try {
                plugin.start()
                val result = JSONObject(plugin.executeString("""
                    (async function() {
                        const renewed = bridge.renewAuth();
                        const r = await ordinary;
                        return JSON.stringify({renewed,code:r.code,body:typeof r.body === 'string' ? r.body : String.fromCharCode(...new Uint8Array(r.body)),headers:r.headers});
                    })()
                """.trimIndent())!!)
                served.get(5, TimeUnit.SECONDS)
                assertTrue(result.getBoolean("renewed"))
                assertEquals(200, result.getInt("code"))
                assertEquals("OK", result.getString("body"))
                assertFalse(result.toString().contains("private-"))
                assertFalse(result.toString().contains("set-cookie", true))
                assertEquals(1, calls.get())
                assertEquals("new", descriptor.getAuth()!!.cookieMap!![domain]!!["renewable"])
                assertFalse(client.isAuthRenewalActive)
            } finally {
                plugin.stop()
                workers.shutdownNow()
            }
        }
    }

    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}, bytes={1}")
        fun cases() = listOf(arrayOf("http", false), arrayOf("http", true), arrayOf("httpimp", false), arrayOf("httpimp", true))
    }
}
