package com.futo.platformplayer

import androidx.test.platform.app.InstrumentationRegistry
import com.futo.platformplayer.api.http.ManagedHttpClient
import com.futo.platformplayer.sabr.*
import com.futo.platformplayer.sabr.proto.*
import com.futo.platformplayer.states.StateApp
import com.google.protobuf.ByteString
import com.google.protobuf.MessageLite
import kotlinx.coroutines.CompletableDeferred
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class SabrReloadDeviceTests {
    private val format = SabrFormat(137, 1, "", "video/mp4", "avc1.64001f", 1000, 1280, 720, 30, 0, 0, null, false, false)
    private val context = byteArrayOf(10, 3, 10, 1, 120)
    @Before fun setup() {
        StateApp.instance.setGlobalContext(InstrumentationRegistry.getInstrumentation().targetContext)
        StateApp.instance.initializeFiles()
    }
    private fun raw(type: Int, bytes: ByteArray) = byteArrayOf(type.toByte(), bytes.size.toByte()) + bytes
    private fun part(type: Int, message: MessageLite) = raw(type, message.toByteArray())
    private fun media(sequence: Int) = part(UmpPartType.MEDIA_HEADER, MediaHeader.newBuilder().setHeaderId(1).setItag(137).setLmt(1).setSequenceNumber(sequence).setStartMs(sequence * 5000L).setDurationMs(5000).setContentLength(1).build()) +
        raw(UmpPartType.MEDIA, byteArrayOf(1, 42)) + raw(UmpPartType.MEDIA_END, byteArrayOf(1))
    private fun until(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5000
        while (!condition()) { check(System.currentTimeMillis() < deadline) { "SABR test timeout" }; Thread.sleep(10) }
    }
    private fun updated(reload: (suspend (String) -> SabrStreamSpec?)? = null, video: String = "test", codec: String = "avc1.64001f"): SabrStreamSpec = SabrStreamSpec(
        httpClientFactory = { ManagedHttpClient() }, serverAbrStreamingUrl = "https://updated.test/media", ustreamerConfig = byteArrayOf(2), videoId = video, isLive = false, durationUs = 30000000,
        videoFormats = listOf(SabrFormat(137, 1, "", "video/mp4", codec, 1000, 1280, 720, 30, 0, 0, null, false, false)), audioFormats = emptyList(), poToken = "bmV3", clientName = 1, clientVersion = "updated", osName = "", osVersion = "", reloadSource = reload)
    private fun client(requests: ConcurrentLinkedQueue<Pair<String, VideoPlaybackAbrRequest>>, reply: () -> ByteArray) = ManagedHttpClient(OkHttpClient.Builder().addInterceptor { chain ->
        val buffer = Buffer(); chain.request().body!!.writeTo(buffer)
        requests.add(chain.request().url.host to VideoPlaybackAbrRequest.parseFrom(buffer.readByteArray()))
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(reply().toResponseBody()).build()
    })
    private fun session(client: ManagedHttpClient, reload: (suspend (String) -> SabrStreamSpec?)?) = SabrSession(client, "https://initial.test/media", byteArrayOf(1), "test", ClientInfo.newBuilder().setClientVersion("initial").build(), "b2xk", false, 30000000, true, reload)

    @Test fun reloadRetainsBuffersAndReplacesSessionParameters() {
        val requests = ConcurrentLinkedQueue<Pair<String, VideoPlaybackAbrRequest>>()
        val calls = AtomicInteger()
        val entered = CountDownLatch(1)
        val pending = CompletableDeferred<SabrStreamSpec?>()
        val http = client(requests) {
            if (calls.incrementAndGet() == 1) media(0) + part(UmpPartType.SABR_CONTEXT_UPDATE, SabrContextUpdate.newBuilder().setType(7).setValue(ByteString.copyFromUtf8("old")).setSendByDefault(true).build()) +
                part(UmpPartType.NEXT_REQUEST_POLICY, NextRequestPolicy.newBuilder().setPlaybackCookie(ByteString.copyFromUtf8("old")).build()) + raw(UmpPartType.RELOAD_PLAYER_RESPONSE, context)
            else media(1) + part(UmpPartType.NEXT_REQUEST_POLICY, NextRequestPolicy.newBuilder().setBackoffTimeMs(60000).build())
        }
        val session = session(http) { encoded -> assertArrayEquals(context, android.util.Base64.decode(encoded, android.util.Base64.DEFAULT)); entered.countDown(); pending.await() }
        try {
            session.setDemand(SabrSession.ROLE_VIDEO, format, 0); session.setPlaybackPosition(2000000); session.start()
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val buffer = session.bufferFor(format)
            assertEquals(1, buffer.segmentCount); assertNull(session.fatalError)
            pending.complete(updated())
            until { buffer.segmentCount == 2 }
            val request = requests.last()
            assertEquals("updated.test", request.first)
            assertArrayEquals(byteArrayOf(2), request.second.videoPlaybackUstreamerConfig.toByteArray())
            assertEquals("updated", request.second.streamerContext.clientInfo.clientVersion)
            assertEquals("new", request.second.streamerContext.poToken.toStringUtf8())
            assertTrue(request.second.streamerContext.playbackCookie.isEmpty)
            assertEquals(0, request.second.streamerContext.sabrContextsCount)
            assertTrue(request.second.clientAbrState.playerTimeMs >= 5000)
            assertSame(buffer, session.bufferFor(format))
        } finally { session.release() }
    }
    @Test fun repeatedReloadWithoutMediaIsBounded() {
        val requests = ConcurrentLinkedQueue<Pair<String, VideoPlaybackAbrRequest>>()
        val calls = AtomicInteger()
        var reload: (suspend (String) -> SabrStreamSpec?)? = null
        reload = { calls.incrementAndGet(); updated(reload) }
        val session = session(client(requests) { raw(UmpPartType.RELOAD_PLAYER_RESPONSE, context) }, reload)
        try {
            session.setDemand(SabrSession.ROLE_VIDEO, format, 0); session.start(); until { session.fatalError != null }
            assertEquals(1, calls.get()); assertEquals(2, requests.size); assertTrue(session.fatalError is SabrReloadRequiredException)
        } finally { session.release() }
    }
    @Test fun incompatibleVideoAndCodecAreRejected() {
        for (change in listOf("video", "codec")) {
            val requests = ConcurrentLinkedQueue<Pair<String, VideoPlaybackAbrRequest>>()
            val session = session(client(requests) { raw(UmpPartType.RELOAD_PLAYER_RESPONSE, context) }) { updated(video = if (change == "video") "other" else "test", codec = if (change == "codec") "other" else "avc1.64001f") }
            try {
                session.setDemand(SabrSession.ROLE_VIDEO, format, 0); session.start(); until { session.fatalError != null }
                assertEquals(1, requests.size); assertEquals("https://initial.test/media", session.exportTransferable().streamingUrl)
            } finally { session.release() }
        }
    }
    @Test fun missingCallbackPreservesTheExistingErrorPath() {
        val requests = ConcurrentLinkedQueue<Pair<String, VideoPlaybackAbrRequest>>()
        val session = session(client(requests) { raw(UmpPartType.RELOAD_PLAYER_RESPONSE, context) }, null)
        try {
            session.setDemand(SabrSession.ROLE_VIDEO, format, 0); session.start(); until { session.fatalError != null }
            assertTrue(session.fatalError is SabrReloadRequiredException); assertEquals(1, requests.size)
        } finally { session.release() }
    }
    @Test fun disposalIgnoresLateReloadCompletion() {
        val requests = ConcurrentLinkedQueue<Pair<String, VideoPlaybackAbrRequest>>()
        val entered = CountDownLatch(1)
        val pending = CompletableDeferred<SabrStreamSpec?>()
        val session = session(client(requests) { raw(UmpPartType.RELOAD_PLAYER_RESPONSE, context) }) { entered.countDown(); pending.await() }
        session.setDemand(SabrSession.ROLE_VIDEO, format, 0); session.start()
        assertTrue(entered.await(5, TimeUnit.SECONDS)); session.release(); pending.complete(updated()); Thread.sleep(100)
        assertEquals(1, requests.size); assertNull(session.fatalError)
    }
}
