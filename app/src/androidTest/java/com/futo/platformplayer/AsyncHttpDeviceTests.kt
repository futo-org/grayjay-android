package com.futo.platformplayer

import androidx.test.platform.app.InstrumentationRegistry
import com.caoccao.javet.values.primitive.V8ValueString
import com.futo.platformplayer.api.media.platforms.js.SourceAuth
import com.futo.platformplayer.api.media.platforms.js.SourcePluginConfig
import com.futo.platformplayer.api.media.platforms.js.internal.JSHttpClient
import com.futo.platformplayer.engine.V8Plugin
import com.futo.platformplayer.states.StateApp
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Real Android V8 + OkHttp/curl JNI against loopback; no media service or account required. */
@RunWith(Parameterized::class)
class AsyncHttpDeviceTests(private val api: String) {
    private lateinit var server: LocalServer
    private lateinit var plugin: V8Plugin
    private val workers = Executors.newCachedThreadPool()

    @Before
    fun setup() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        StateApp.instance.setGlobalContext(context)
        StateApp.instance.initializeFiles()
        server = LocalServer()
        val config = SourcePluginConfig(name = "Async HTTP test", packages = listOf("Http", "HttpImp"), allowUrls = listOf("127.0.0.1"))
        val auth = SourceAuth(
            headers = mapOf("127.0.0.1" to mapOf("X-Auth" to "authenticated")),
            cookieMap = hashMapOf("127.0.0.1" to hashMapOf("session" to "test"))
        )
        plugin = V8Plugin(context, config, "", JSHttpClient(null, config = config), JSHttpClient(null, auth = auth, config = config))
        plugin.start()
    }

    @After
    fun cleanup() {
        if (::server.isInitialized) server.release.countDown()
        if (::plugin.isInitialized) plugin.stop()
        if (::server.isInitialized) server.close()
        workers.shutdownNow()
    }

    private fun evaluate(script: String): String = (plugin.execute(script) as V8ValueString).use { it.value }

    @Test(timeout = 20000)
    fun concurrentTransfersLeaveRuntimeAvailable() {
        val pending = workers.submit(Callable {
            evaluate("Promise.all([$api.GETAsync('${server.url}/gate/1', {}, false, false), $api.GETAsync('${server.url}/gate/2', {}, false, false)]).then(rs => rs.map(r => r.body).join(','))")
        })
        try {
            assertTrue("Both native transfers must arrive before either is released", server.arrived.await(5, TimeUnit.SECONDS))
            assertEquals(42, plugin.executeInteger("21 * 2"))
        } finally { server.release.countDown() }
        assertEquals("/gate/1,/gate/2", pending.get(5, TimeUnit.SECONDS))
    }

    @Test(timeout = 20000)
    fun packageAndClientMethodsSupportTextAndBytes() {
        assertEquals("/text", evaluate("$api.GETAsync('${server.url}/text', {}, false, false).then(r => r.body)"))
        assertEquals("body", evaluate("$api.POSTAsync('${server.url}/echo', 'body', {}, false, false).then(r => r.body)"))
        assertEquals("/request", evaluate("$api.requestAsync('GET', '${server.url}/request', {}, false, false).then(r => r.body)"))
        assertEquals("put", evaluate("$api.requestWithBodyAsync('PUT', '${server.url}/echo', 'put', {}, false, false).then(r => r.body)"))
        assertEquals("0,128,255", evaluate("$api.GETAsync('${server.url}/bytes', {}, false, true).then(r => Array.from(new Uint8Array(r.body)).join(','))"))
        assertEquals("1,2", evaluate("$api.POSTAsync('${server.url}/echo', new Uint8Array([9,1,2,9]).subarray(1,3), {}, false, true).then(r => Array.from(new Uint8Array(r.body)).join(','))"))
        assertEquals("/client", evaluate("$api.getDefaultClient(false).GETAsync('${server.url}/client', {}, false).then(r => r.body)"))
        assertEquals("post", evaluate("$api.getDefaultClient(false).POSTAsync('${server.url}/echo', 'post', {}, false).then(r => r.body)"))
        assertEquals("/client-request", evaluate("$api.getDefaultClient(false).requestAsync('GET', '${server.url}/client-request', {}, false).then(r => r.body)"))
        assertEquals("patch", evaluate("$api.getDefaultClient(false).requestWithBodyAsync('PATCH', '${server.url}/echo', 'patch', {}, false).then(r => r.body)"))
    }

    @Test(timeout = 20000)
    fun batchesAreOrderedAndSnapshotBeforeDispatch() {
        assertEquals("/one,,/two", evaluate("$api.batch().GET('${server.url}/one', {}, false).DUMMY().GET('${server.url}/two', {}, false).executeAsync().then(rs => { if (!Array.isArray(rs)) throw Error('Not a JS array'); return rs.map(r => r ? r.body : '').join(','); })"))
        assertEquals("1", evaluate("(() => { const batch=$api.batch().GET('${server.url}/one', {}, false); const pending=batch.executeAsync(); batch.DUMMY(); return pending.then(rs => String(rs.length)); })()"))
        assertEquals("0", evaluate("$api.batch().executeAsync().then(rs => String(rs.length))"))
    }

    @Test(timeout = 20000)
    fun defaultHeadersAuthAndCookieSettingsArePreserved() {
        evaluate("(() => { $api.getDefaultClient(true).setDefaultHeaders({'X-Test':'default'}); return 'ok'; })()")
        val headers = JSONObject(evaluate("$api.getDefaultClient(true).GETAsync('${server.url}/headers', {}, false).then(r => r.body)"))
        assertEquals("default", headers.getString("custom"))
        assertEquals("authenticated", headers.getString("auth"))
        assertTrue(headers.getString("cookie").contains("session=test"))
        assertEquals("explicit", evaluate("$api.getDefaultClient(true).GETAsync('${server.url}/headers', {'X-Test':'explicit'}, false).then(r => JSON.parse(r.body).custom)"))
        assertEquals("true", evaluate("$api.GETAsync('${server.url}/headers', {}, true, false).then(r => String(r.headers['x-private'] === undefined))"))
    }

    @Test(timeout = 20000)
    fun errorsRejectAndHttpStatusesRemainResponses() {
        assertEquals("true", evaluate("$api.GETAsync('${server.url.replace("127.0.0.1", "localhost")}/', {}, false, false).then(() => 'false', e => String(/non-whitelisted/.test(e.message)))"))
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { closed ->
            val port = closed.localPort
            closed.close()
            assertEquals("true", evaluate("$api.GETAsync('http://127.0.0.1:$port/', {}, false, false).then(() => 'false', e => String(!!e.message))"))
        }
        assertEquals("503:false", evaluate("$api.GETAsync('${server.url}/status', {}, false, false).then(r => r.code + ':' + r.isOk)"))
    }

    @Test(timeout = 20000)
    fun inputSnapshotsAndCurlOptionsArePreserved() {
        assertEquals("original", evaluate("(() => { const h={'X-Test':'original'}; const p=$api.GETAsync('${server.url}/headers', h, false, false); h['X-Test']='changed'; return p.then(r => JSON.parse(r.body).custom); })()"))
        assertEquals("7,8", evaluate("(() => { const b=new Uint8Array([7,8]); const p=$api.POSTAsync('${server.url}/echo', b, {}, false, true); b.fill(9); return p.then(r => Array.from(new Uint8Array(r.body)).join(',')); })()"))
        if (api != "httpimp") return
        assertEquals("0,128,255", evaluate("httpimp.batch().GET('${server.url}/bytes', {}, false, {useByteResponses:true,useBuiltInHeaders:false,impersonateTarget:'chrome136'}).executeAsync().then(rs => Array.from(new Uint8Array(rs[0].body)).join(','))"))
        assertEquals("true", evaluate("httpimp.GETAsync('${server.url}/gate/timeout', {}, false, false, {timeoutMs:100}).then(() => 'false', e => String(/timeout|timed out/i.test(e.message)))"))
    }

    @Test(timeout = 20000)
    fun stopCancelsWaitersAndDropsLateResults() {
        val pending = workers.submit(Callable { evaluate("$api.GETAsync('${server.url}/gate/stop', {}, false, false).then(r => { throw Error('Late callback ran'); })") })
        assertTrue(server.firstArrival.await(5, TimeUnit.SECONDS))
        plugin.stop()
        try {
            pending.get(5, TimeUnit.SECONDS)
            fail("Stopped plugin must cancel its pending promise")
        } catch (expected: ExecutionException) {
            assertTrue(expected.cause.toString(), expected.cause is java.util.concurrent.CancellationException)
        }
        server.release.countDown()
    }

    @Test(timeout = 20000)
    fun packagesCanRunAgainAfterRuntimeRestart() {
        assertEquals("/before", evaluate("$api.GETAsync('${server.url}/before', {}, false, false).then(r => r.body)"))
        plugin.stop()
        plugin.start()
        assertEquals("/after", evaluate("$api.GETAsync('${server.url}/after', {}, false, false).then(r => r.body)"))
    }

    @Test(timeout = 20000)
    fun curlFeatureIsAdvertisedAndDefaultArgumentsBind() {
        assertEquals("true", evaluate("String(bridge.supportedFeatures.includes('AsyncHttpImp'))"))
        if (api == "httpimp")
            assertEquals("/defaults", evaluate("httpimp.GETAsync('${server.url}/defaults').then(r => r.body)"))
    }


    @Test(timeout = 20000)
    fun authHeaderOptionsAreSnapshottedAcrossAsyncEntryPoints() {
        val result = org.json.JSONArray(evaluate("""
            (async () => {
                const url = '${server.url}/headers';
                const options = {authHeaders:false};
                const client = $api.newClient(true);
                const requests = [
                    $api.GETAsync(url, {}, true, false, options),
                    $api.POSTAsync(url, 'payload', {}, true, false, options),
                    $api.requestAsync('GET', url, {}, true, false, options),
                    $api.requestWithBodyAsync('POST', url, 'payload', {}, true, false, options),
                    client.GETAsync(url, {}, false, options),
                    client.POSTAsync(url, 'payload', {}, false, options),
                    client.requestAsync('GET', url, {}, false, options),
                    client.requestWithBodyAsync('POST', url, 'payload', {}, false, options)
                ];
                if ('$api' === 'httpimp')
                    requests.push($api.batch().GET(url, {}, true, options).executeAsync().then(rs => rs[0]));
                options.authHeaders = true;
                return JSON.stringify((await Promise.all(requests)).map(r => ({body:JSON.parse(r.body),headers:r.headers})));
            })()
        """.trimIndent()))
        assertEquals(if (api == "httpimp") 9 else 8, result.length())
        for (i in 0 until result.length()) {
            val response = result.getJSONObject(i)
            assertEquals("", response.getJSONObject("body").getString("auth"))
            assertTrue(response.getJSONObject("body").getString("cookie").contains("session=test"))
            assertFalse(response.getJSONObject("headers").toString().contains("x-private", true))
        }
    }

    private class LocalServer : AutoCloseable {
        private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        private val executor = Executors.newCachedThreadPool()
        private val active = ConcurrentHashMap.newKeySet<Socket>()
        val release = CountDownLatch(1)
        val arrived = CountDownLatch(2)
        val firstArrival = CountDownLatch(1)
        val requests = AtomicInteger()
        val url = "http://127.0.0.1:${socket.localPort}"

        init {
            executor.submit {
                try {
                    while (!socket.isClosed) {
                        val connection = socket.accept()
                        active.add(connection)
                        executor.submit { respond(connection) }
                    }
                } catch (_: java.net.SocketException) { }
            }
        }

        private fun line(input: BufferedInputStream): String {
            val buffer = StringBuilder()
            while (true) {
                val c = input.read()
                if (c < 0 || c == 10) return buffer.toString().trimEnd('\r')
                buffer.append(c.toChar())
            }
        }

        private fun respond(connection: Socket) {
            try {
                connection.use {
                    val input = BufferedInputStream(it.getInputStream())
                    val path = line(input).split(' ').getOrElse(1) { "/" }
                    val headers = mutableMapOf<String, String>()
                    while (true) {
                        val header = line(input)
                        if (header.isEmpty()) break
                        val key = header.substringBefore(':').lowercase()
                        headers[key] = header.substringAfter(':').trim()
                    }
                    val body = ByteArray(headers["content-length"]?.toInt() ?: 0)
                    var offset = 0
                    while (offset < body.size) {
                        val count = input.read(body, offset, body.size - offset)
                        if (count < 0) break
                        offset += count
                    }
                    requests.incrementAndGet()
                    if (path.startsWith("/gate/")) {
                        firstArrival.countDown()
                        arrived.countDown()
                        release.await(10, TimeUnit.SECONDS)
                    }
                    val response = when (path) {
                        "/bytes" -> byteArrayOf(0, 128.toByte(), 255.toByte())
                        "/echo" -> body
                        "/headers" -> JSONObject().put("custom", headers["x-test"] ?: "")
                            .put("auth", headers["x-auth"] ?: "").put("cookie", headers["cookie"] ?: "").toString().toByteArray()
                        else -> path.toByteArray()
                    }
                    val status = if (path == "/status") "503 Service Unavailable" else "200 OK"
                    val output = it.getOutputStream()
                    output.write("HTTP/1.1 $status\r\nContent-Type: application/octet-stream\r\nX-Private: secret\r\nContent-Length: ${response.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    output.write(response)
                    output.flush()
                }
            } catch (_: java.io.IOException) { }
            finally { active.remove(connection) }
        }

        override fun close() {
            release.countDown()
            socket.close()
            active.forEach { runCatching { it.close() } }
            executor.shutdownNow()
        }
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun transports() = listOf(arrayOf("http"), arrayOf("httpimp"))
    }
}
