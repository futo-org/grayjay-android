package com.futo.platformplayer.api.http

import androidx.collection.arrayMapOf
import com.futo.platformplayer.Settings
import com.futo.platformplayer.SettingsDev
import com.futo.platformplayer.constructs.Event1
import com.futo.platformplayer.ensureNotMainThread
import com.futo.platformplayer.logging.Logger
import com.futo.platformplayer.states.StateApp
import com.futo.platformplayer.stores.FragmentedStorage
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.time.Duration
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import com.futo.platformplayer.api.media.models.modifier.IRequestModifier
import kotlin.system.measureTimeMillis

open class ManagedHttpClient {
    protected var _builderTemplate: OkHttpClient.Builder;

    private var client: OkHttpClient;

    private var onBeforeRequest : ((Request) -> Unit)? = null;
    private var onAfterRequest : ((Request, Response) -> Unit)? = null;

    var user_agent = "Mozilla/5.0 (Windows NT 10.0; rv:91.0) Gecko/20100101 Firefox/91.0"

    fun setTimeout(timeout: Long) {
        rebuildClient {
            it.callTimeout(Duration.ofMillis(client.callTimeoutMillis.toLong()))
                .writeTimeout(Duration.ofMillis(client.writeTimeoutMillis.toLong()))
                .readTimeout(Duration.ofMillis(client.readTimeoutMillis.toLong()))
                .connectTimeout(Duration.ofMillis(timeout));
        }
    }

    fun setCallTimeout(timeoutMs: Long) {
        rebuildClient { it.callTimeout(Duration.ofMillis(timeoutMs)) }
    }

    fun setReadTimeout(timeoutMs: Long) {
        rebuildClient { it.readTimeout(Duration.ofMillis(timeoutMs)) }
    }

    private val trustAllCerts = arrayOf<TrustManager>(
      object: X509TrustManager {
          override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) { }
          override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) { }
          override fun getAcceptedIssuers(): Array<X509Certificate> {
              return arrayOf();
          }
      }
    );
    private fun trustAllCertificates(builder: OkHttpClient.Builder) {
        val sslContext = SSLContext.getInstance("SSL");
        sslContext.init(null, trustAllCerts, SecureRandom());
        builder.sslSocketFactory(sslContext.socketFactory, trustAllCerts[0] as X509TrustManager);
        builder.hostnameVerifier { a, b ->
            return@hostnameVerifier true;
        }
        Logger.w(TAG, "Creating INSECURE client (TrustAll)");
    }

    private fun applyMergedTrustStore(builder: OkHttpClient.Builder) {
        val pair = getOrBuildCompositeTrustStore() ?: return;
        builder.sslSocketFactory(pair.first, pair.second);
    }

    constructor(builder: OkHttpClient.Builder = OkHttpClient.Builder()) {
        _builderTemplate = builder;
        if(FragmentedStorage.isInitialized && StateApp.instance.isMainActive && SettingsDev.instance.developerMode && SettingsDev.instance.networking.allowAllCertificates)
            trustAllCertificates(builder);
        else if(FragmentedStorage.isInitialized && Settings.instance.browsing.useDownloadedCABundle)
            applyMergedTrustStore(builder);
        client = buildClientFrom(builder);
    }

    fun rebuildClient(modify: (OkHttpClient.Builder) -> OkHttpClient.Builder) {
        _builderTemplate = modify(_builderTemplate);
        client = buildClientFrom(_builderTemplate);
    }

    private fun buildClientFrom(builder: OkHttpClient.Builder): OkHttpClient =
        builder.build().newBuilder()
            .addNetworkInterceptor { chain ->
                val request = beforeRequest(chain.request());
                return@addNetworkInterceptor afterRequest(chain.proceed(request));
            }.build();

    fun close() {
        try { client.dispatcher.executorService.shutdown(); } catch(_: Throwable) {}
        try { client.connectionPool.evictAll(); } catch(_: Throwable) {}
    }

    open fun clone(): ManagedHttpClient {
        val clonedClient = ManagedHttpClient(_builderTemplate);
        clonedClient.user_agent = user_agent;
        return clonedClient;
    }

    private fun applyModifier(url: String, headers: MutableMap<String, String>, modifier: IRequestModifier?): Pair<String, MutableMap<String, String>> {
        if (modifier == null) return Pair(url, headers)
        val modified = modifier.modifyRequest(url, headers)
        return Pair(modified.url ?: url, modified.headers.toMutableMap())
    }

    fun tryHead(url: String, modifier: IRequestModifier? = null): Map<String, String>? {
        ensureNotMainThread()
        try {
            val result = head(url, HashMap(), modifier);
            result.body?.close();
            if(result.isOk)
                return result.getHeadersFlat();
            else
                return null;
        }
        catch(ex: Throwable) {
            //Ignore
            return null;
        }
    }

    fun socket(url: String, headers: MutableMap<String, String> = HashMap(), listener: SocketListener): Socket {
        ensureNotMainThread()
        val requestBuilder: okhttp3.Request.Builder = okhttp3.Request.Builder()
            .url(url);
        if(user_agent.isNotEmpty() && !headers.any { it.key.lowercase() == "user-agent" })
            requestBuilder.addHeader("User-Agent", user_agent)

        for (pair in headers.entries)
            requestBuilder.header(pair.key, pair.value);

        val request = requestBuilder.build();

        val websocket = client.newWebSocket(request, object: WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
                super.onOpen(webSocket, response);
                listener.open();
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                super.onMessage(webSocket, text)
                listener.message(text);
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                super.onClosing(webSocket, code, reason);
                listener.closing(code, reason);
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                super.onClosed(webSocket, code, reason);
                listener.closed(code, reason);
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: okhttp3.Response?) {
                super.onFailure(webSocket, t, response);
                try { response?.close() } catch (_: Throwable) {}
                listener.failure(t);
            }
        });
        return Socket(websocket);
    }

    fun get(url : String, headers : MutableMap<String, String> = HashMap<String, String>(), modifier: IRequestModifier? = null) : Response {
        val (finalUrl, finalHeaders) = applyModifier(url, headers, modifier)
        return execute(Request(finalUrl, "GET", null, finalHeaders));
    }

    fun head(url : String, headers : MutableMap<String, String> = HashMap<String, String>(), modifier: IRequestModifier? = null) : Response {
        val (finalUrl, finalHeaders) = applyModifier(url, headers, modifier)
        return execute(Request(finalUrl, "HEAD", null, finalHeaders));
    }

    fun post(url : String, headers : MutableMap<String, String> = HashMap<String, String>()) : Response {
        return execute(Request(url, "POST", ByteArray(0), headers));
    }
    fun post(url : String, body : String, headers : MutableMap<String, String> = HashMap<String, String>()) : Response {
        return post(url, body.toByteArray(), headers);
    }
    fun post(url : String, body : ByteArray, headers : MutableMap<String, String> = HashMap<String, String>()) : Response {
        return execute(Request(url, "POST", body, headers));
    }

    fun requestMethod(method: String, url : String, headers : MutableMap<String, String> = HashMap<String, String>()) : Response {
        return execute(Request(url, method, null, headers));
    }
    fun requestMethod(method: String, url : String, body: String?, headers : MutableMap<String, String> = HashMap<String, String>()) : Response {
        return execute(Request(url, method, body?.toByteArray(), headers));
    }

    fun execute(request : Request) : Response {
        ensureNotMainThread();

        //beforeRequest(request);

        Logger.v(TAG, "HTTP Request [${request.method}] ${request.url} - [${if(request.body != null) request.body.size else 0}]");

        var requestBody: RequestBody? = null
        if (request.body != null) {
            val ct = request.getContentType();
            if(ct != null)
                requestBody = request.body.toRequestBody(ct.toMediaTypeOrNull(), 0, request.body.size);
            else
                requestBody = request.body.toRequestBody(null, 0, request.body.size);
        }

        val requestBuilder: okhttp3.Request.Builder = okhttp3.Request.Builder()
            .method(request.method, requestBody)
            .url(request.url);
        if(user_agent.isNotEmpty() && !request.headers.any { it.key.lowercase() == "user-agent" })
            requestBuilder.addHeader("User-Agent", user_agent)

        for (pair in request.headers.entries)
            requestBuilder.header(pair.key, pair.value);

        request.authHeaders?.let { requestBuilder.tag(AuthHeadersOption::class.java, AuthHeadersOption(it)) }
        val response: okhttp3.Response;
        val resp: Response;

        val time = measureTimeMillis {
            val call = client.newCall(requestBuilder.build());
            request.onCallCreated.emit(call);
            response = call.execute()
            try {
                resp = Response(
                    response.code,
                    response.request.url.toString(),
                    response.message,
                    response.headers.toMultimap(),
                    response.body
                )
            } catch (ex: Throwable) {
                try { response.close() } catch (_: Throwable) {}
                throw ex
            }
        }
        if(true)
            Logger.v(TAG, "HTTP Response [${request.method}] ${request.url} - [${time}ms]");

        //afterRequest(request, resp);
        return resp;
    }

    //Set Listeners
    open fun beforeRequest(request: okhttp3.Request): okhttp3.Request {
        return request;
    }
    open fun afterRequest(resp: okhttp3.Response): okhttp3.Response {
        return resp;
    }


    data class AuthHeadersOption(val apply: Boolean)

    class Request
    {
        val url : String;
        val method : String;
        val body : ByteArray?;
        val headers : MutableMap<String, String>;

        var authHeaders: Boolean? = null
        val onCallCreated = Event1<Call>();

        constructor(url : String, method : String, body : ByteArray?, headers : MutableMap<String, String> = HashMap<String, String>()) {
            this.url = url;
            this.method = method;
            this.body = body;
            this.headers = headers;
        }

        fun getContentType(): String? {
            val ct = headers.keys.find { it.lowercase() == "content-type" };
            if(ct != null)
                return headers[ct];
            return null;
        }
    }

    //TODO: Wrap ResponseBody into a non-library class?
    class Response : java.io.Closeable
    {
        val code : Int;
        val url : String;
        val message : String;
        val headers : Map<String, List<String>>;
        val body : ResponseBody?;

        val isOk : Boolean get() = code >= 200 && code < 300;

        override fun close() {
            try { body?.close() } catch (_: Throwable) {}
        }

        constructor(code : Int, url : String, msg : String, headers : Map<String, List<String>>, body : ResponseBody?) {
            this.code = code;
            this.url = url;
            this.message = msg;
            this.headers = headers;
            this.body = body;
        }

        fun getHeader(key: String): List<String>? {
            for(header in headers) {
                if (header.key.equals(key, ignoreCase = true)) {
                    return header.value;
                };
            }

            return null;
        }

        fun getHeaderFlat(key: String): String? {
            for(header in headers) {
                if (header.key.equals(key, ignoreCase = true)) {
                    return header.value.joinToString(", ")
                };
            }

            return null;
        }

        fun getHeadersFlat(): MutableMap<String, String> {
            val map = HashMap<String, String>();
            for(header in headers)
                map.put(header.key, header.value.joinToString(", "));
            return map;
        }
    }

    class Socket {
        private val socket: WebSocket;

        constructor(socket: WebSocket) {
            this.socket = socket;
        }

        fun send(msg: String) {
            ensureNotMainThread()
            socket.send(msg);
        }

        fun close(code: Int, reason: String) {
            socket.close(code, reason);
        }
    }
    interface SocketListener {
        fun open();
        fun message(msg: String);
        fun closing(code: Int, reason: String);
        fun closed(code: Int, reason: String);
        fun failure(exception: Throwable);
    }

    companion object {
        val TAG = "ManagedHttpClient";

        @Volatile private var _cachedCompositePair: Pair<SSLSocketFactory, X509TrustManager>? = null;
        @Volatile private var _cachedCompositeMtime: Long = -1L;
        private val _compositeBuildLock = Any();

        private fun getOrBuildCompositeTrustStore(): Pair<SSLSocketFactory, X509TrustManager>? {
            val context = StateApp.instance.contextOrNull ?: return null;
            val bundleFile = File(context.noBackupFilesDir, "curl-ca-bundle.pem");
            if (!bundleFile.exists()) {
                Logger.w(TAG, "useDownloadedCABundle requested but bundle file not present yet");
                return null;
            }
            val modTime = bundleFile.lastModified();

            val cached = _cachedCompositePair;
            if (cached != null && _cachedCompositeMtime == modTime) {
                return cached;
            }

            synchronized(_compositeBuildLock) {
                val recheck = _cachedCompositePair;
                if (recheck != null && _cachedCompositeMtime == modTime) {
                    return recheck;
                }

                try {
                    val defaultAlgo = TrustManagerFactory.getDefaultAlgorithm();

                    val platformTmf = TrustManagerFactory.getInstance(defaultAlgo);
                    platformTmf.init(null as KeyStore?);
                    val platformTm = platformTmf.trustManagers.firstOrNull { it is X509TrustManager } as? X509TrustManager
                        ?: return null;

                    val bundleKeyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) };
                    val cf = CertificateFactory.getInstance("X.509");
                    val certs = bundleFile.inputStream().use { cf.generateCertificates(it) };
                    certs.forEachIndexed { i, cert -> bundleKeyStore.setCertificateEntry("bundle-$i", cert) };
                    val bundleTmf = TrustManagerFactory.getInstance(defaultAlgo);
                    bundleTmf.init(bundleKeyStore);
                    val bundleTm = bundleTmf.trustManagers.firstOrNull { it is X509TrustManager } as? X509TrustManager
                        ?: return null;

                    val composite = object : X509TrustManager {
                        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                            platformTm.checkClientTrusted(chain, authType);
                        }
                        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                            try {
                                platformTm.checkServerTrusted(chain, authType);
                            } catch (primary: CertificateException) {
                                bundleTm.checkServerTrusted(chain, authType);
                            }
                        }
                        override fun getAcceptedIssuers(): Array<X509Certificate> {
                            return platformTm.acceptedIssuers + bundleTm.acceptedIssuers;
                        }
                    };

                    val sslContext = SSLContext.getInstance("TLS");
                    sslContext.init(null, arrayOf<TrustManager>(composite), SecureRandom());
                    val pair = Pair(sslContext.socketFactory, composite as X509TrustManager);
                    _cachedCompositePair = pair;
                    _cachedCompositeMtime = modTime;
                    Logger.i(TAG, "Built platform+bundle composite trust manager (${certs.size} extra certs from cacert.pem); cached until bundle mtime changes");
                    return pair;
                } catch (ex: Throwable) {
                    Logger.e(TAG, "Failed to build downloaded CA bundle; will use platform default", ex);
                    return null;
                }
            }
        }
    }
}