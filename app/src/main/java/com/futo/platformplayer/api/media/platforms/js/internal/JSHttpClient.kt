package com.futo.platformplayer.api.media.platforms.js.internal

import android.net.Uri
import com.futo.platformplayer.api.http.ManagedHttpClient
import com.futo.platformplayer.api.media.platforms.js.DevJSClient
import com.futo.platformplayer.api.media.platforms.js.JSClient
import com.futo.platformplayer.api.media.platforms.js.SourceAuth
import com.futo.platformplayer.api.media.platforms.js.SourceCaptchaData
import com.futo.platformplayer.api.media.platforms.js.SourcePluginConfig
import com.futo.platformplayer.api.media.platforms.js.SourcePluginDescriptor
import com.futo.platformplayer.api.media.platforms.js.models.JSRequest
import com.futo.platformplayer.api.media.platforms.js.models.JSRequestModifier
import com.futo.platformplayer.developer.DeveloperEndpoints
import com.futo.platformplayer.engine.exceptions.ScriptImplementationException
import com.futo.platformplayer.matchesDomain
import com.futo.platformplayer.states.StateDeveloper
import com.futo.platformplayer.logging.Logger
import com.futo.platformplayer.states.StatePlugins
import com.google.common.net.MediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okio.GzipSource
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.UUID

class JSHttpClient : ManagedHttpClient {
    private val _jsClient: JSClient?;
    private val _jsConfig: SourcePluginConfig?;
    val config get() = _jsConfig
    private val _auth: SourceAuth?;
    private val _captcha: SourceCaptchaData?;
    private val _authDescriptor: SourcePluginDescriptor?
    private val _renewalClient: OkHttpClient?
    private val _authLoginGeneration: Long?
    private val authCookieSource: AuthCookieSource?

    val clientId = UUID.randomUUID().toString();

    var doApplyAuthHeaders: Boolean = true
    private var currentHeaderMap: Map<String, Map<String, String>> = emptyMap()
    var doUpdateCookies: Boolean = true;
    var doApplyCookies: Boolean = true;
    var doAllowNewCookies: Boolean = true;
    val isLoggedIn: Boolean get() = _auth != null && (_authDescriptor == null ||
        (_authLoginGeneration == _authDescriptor.authLoginGeneration));

    private var _currentCookieMap: HashMap<String, HashMap<String, String>>;
    private var _otherCookieMap: HashMap<String, HashMap<String, String>>;

    constructor(jsClient: JSClient?, auth: SourceAuth? = null, captcha: SourceCaptchaData? = null, config: SourcePluginConfig? = null,
                authDescriptor: SourcePluginDescriptor? = jsClient?.descriptor, renewalClient: OkHttpClient? = null, authLoginGeneration: Long? = authDescriptor?.authLoginGeneration,
                authCookieSource: AuthCookieSource? = if (jsClient != null) WebViewAuthCookieSource else null) : super(
            //Temporary ugly solution for DevPortal proxy support
            (if((jsClient?.config?.id == StateDeveloper.DEV_ID || jsClient == null) && StateDeveloper.instance.devProxy != null)
                OkHttpClient.Builder().proxy(Proxy(Proxy.Type.HTTP,
                    InetSocketAddress(StateDeveloper.instance.devProxy!!.url, StateDeveloper.instance.devProxy!!.port)
                ))
            else
                OkHttpClient.Builder())
        ) {
        _jsClient = jsClient;
        _jsConfig = config;
        _auth = auth;
        currentHeaderMap = auth?.headers?.mapValues { HashMap(it.value) } ?: emptyMap();
        _captcha = captcha;
        _authDescriptor = authDescriptor
        _renewalClient = renewalClient
        _authLoginGeneration = authLoginGeneration
        this.authCookieSource = authCookieSource

        _currentCookieMap = hashMapOf();
        _otherCookieMap = hashMapOf();
        if(!auth?.cookieMap.isNullOrEmpty()) {
            for(domainCookies in auth!!.cookieMap!!)
                _currentCookieMap.put(domainCookies.key, HashMap(domainCookies.value));
        }
        if(!captcha?.cookieMap.isNullOrEmpty()) {
            for(domainCookies in captcha!!.cookieMap!!) {
                if(_currentCookieMap.containsKey(domainCookies.key))
                    _currentCookieMap[domainCookies.key]?.putAll(domainCookies.value);
                else
                    _currentCookieMap.put(domainCookies.key, HashMap(domainCookies.value));
            }
        }

    }

    private fun syncStoredAuthHeaders(): Boolean {
        val descriptor = _authDescriptor ?: return false
        if (!isLoggedIn) return false
        val expected = descriptor.authEncrypted ?: return false
        val current = descriptor.getAuth() ?: return false
        var changed = false
        val applied = descriptor.refreshAuth(expected, null, _authLoginGeneration) {
            changed = current.headers.any { (domain, fields) -> fields.any { (name, value) -> value.isNotEmpty() && currentHeaderMap[domain]?.get(name) != value } }
            currentHeaderMap = current.headers.mapValues { HashMap(it.value) }
            if (doApplyCookies && doUpdateCookies) synchronized(_currentCookieMap) {
                for (binding in (_jsConfig ?: _jsClient?.config)?.authentication?.credentials?.values ?: emptyList()) {
                    if (binding.kind != "cookie") continue
                    try {
                        AuthExchange.sameSelection(_auth!!, current, binding)
                        val name = AuthExchange.cookieName(current, binding)
                        val source = current.cookieMap!!.filterKeys { it.equals(binding.domain, true) }.values.single()
                        val target = _currentCookieMap.filterKeys { it.equals(binding.domain, true) }.values.singleOrNull() ?: continue
                        val value = source[name]
                        if (value == null) target.remove(name) else { changed = changed || target[name] != value; target[name] = value }
                    } catch (_: Exception) { }
                }
            }

        }
        return applied && changed
    }
    private fun currentAuthHeaders(): Map<String, Map<String, String>> { syncStoredAuthHeaders(); return currentHeaderMap }

    val hasAuthentication: Boolean get() = _auth != null
    @Volatile internal var isAuthRenewalActive = false
        private set
    private var renewalDeadline = 0L
    private var renewalFailed = false
    private var renewalThread = 0L
    internal val isAuthRenewalInvocation: Boolean
        get() = isAuthRenewalActive && renewalThread == Thread.currentThread().id
    private var privateExchangesCompleted = 0

    private var renewalBase: SourceAuth? = null
    private var renewalPending: SourceAuth? = null
    private var renewalObservedSourceSeen: Map<String, Map<String, String>> = emptyMap()
    private val renewalPendingChanges = mutableListOf<AuthCookieChange>()
    private val renewalPublications = mutableListOf<() -> Unit>()
    private var renewalRequestCount = 0
    private var renewalUnauthorized = false
    private var renewalUnsafeFailure = false

    private fun browserRenewalCandidate(base: SourceAuth): SourceAuth? {
        val config = _jsConfig ?: _jsClient?.config ?: return null
        val rules = config.authentication?.cookieRefresh ?: return null
        if (!config.authentication?.credentials.isNullOrEmpty() || !doApplyCookies || !doUpdateCookies || !doAllowNewCookies) return null
        val snapshot = try { authCookieSource?.readCookies(rules.keys) } catch (_: Exception) { null } ?: return null
        var candidate = base.copy(cookieSourceSeen = renewalObservedSourceSeen)
        var changed = false
        for ((domain, _) in rules) {
            val merged = AuthCookieRefresh.mergeCookieSource(rules, domain.trimStart('.'), _auth!!, candidate, snapshot) ?: continue
            candidate = merged.first
            changed = changed || merged.second
        }
        renewalObservedSourceSeen = candidate.cookieSourceSeen
        return candidate.takeIf { changed }
    }

    fun renewAuth(callback: () -> Boolean): Boolean {
        val descriptor = _authDescriptor ?: return false
        if (_auth == null || !isLoggedIn || isAuthRenewalActive) return false
        synchronized(descriptor.authRenewalLock) {
            try {
                syncStoredAuthHeaders()
                val before = descriptor.getAuth() ?: return false
                if (System.currentTimeMillis() < descriptor.authRenewalNotBefore) return false
                if (descriptor.deferAuthRenewal(60000) && _jsClient != null) StatePlugins.instance.saveRefreshedAuth(descriptor)
                renewalDeadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10)
                renewalThread = Thread.currentThread().id
                renewalRequestCount = 0
                renewalBase = before
                renewalObservedSourceSeen = before.cookieSourceSeen
                val candidate = browserRenewalCandidate(before)
                renewalPending = candidate ?: before.copy(cookieSourceSeen = renewalObservedSourceSeen)
                isAuthRenewalActive = true
                fun attempt(): Boolean {
                    renewalPendingChanges.clear()
                    renewalFailed = false
                    renewalUnauthorized = false
                    renewalUnsafeFailure = false
                    privateExchangesCompleted = 0
                    val completed = callback()
                    return completed && !renewalFailed && privateExchangesCompleted > 0 && System.nanoTime() < renewalDeadline && isLoggedIn
                }
                if (attempt()) return true
                if (!renewalUnauthorized || renewalUnsafeFailure || privateExchangesCompleted != 0 || !isLoggedIn || System.nanoTime() >= renewalDeadline) return false
                renewalPending = if (candidate != null) before.copy(cookieSourceSeen = candidate.cookieSourceSeen)
                    else browserRenewalCandidate(before) ?: return false
                return attempt()
            } catch (_: Exception) { return false }
            finally {
                isAuthRenewalActive = false; renewalPending = null; renewalBase = null
                val publications = renewalPublications.toList(); renewalPublications.clear()
                for (publish in publications) publish()
            }
        }
    }

    internal fun requestAuthRenewal(method: String, url: String, body: ByteArray?, headers: Map<String, String>, authenticated: Boolean, authHeaders: Boolean = true, consumeCookies: Boolean = true, acceptRedirects: Boolean = false, transport: ((okhttp3.Request, Int) -> okhttp3.Response)? = null): ManagedHttpClient.Response {
        try {
            val config = _jsConfig ?: _jsClient?.config ?: throw IllegalStateException()
            val descriptor = _authDescriptor ?: throw IllegalStateException()
            val uri = java.net.URI(url)
            if (!isAuthRenewalActive || renewalFailed || !isLoggedIn || renewalThread != Thread.currentThread().id ||
                System.nanoTime() >= renewalDeadline || ++renewalRequestCount > 12 || uri.scheme != "https" ||
                uri.userInfo != null || uri.fragment != null || uri.port !in listOf(-1, 443) || !config.isUrlAllowed(url) ||
                method !in listOf("GET", "POST") || (method == "GET" && body != null) ||
                headers.keys.any { it.lowercase() in listOf("host", "content-length") }) throw IllegalStateException()
            if (authenticated && renewalPending == null) syncStoredAuthCookies(url)
            val payload = if (method == "POST") (body ?: ByteArray(0)).toRequestBody(headers.entries.firstOrNull { it.key.equals("content-type", true) }?.value?.toMediaTypeOrNull()) else null
            val request = okhttp3.Request.Builder().url(url).method(method, payload)
            for ((name, value) in headers) request.header(name, value)
            if (headers.keys.none { it.equals("user-agent", true) }) request.header("User-Agent", _auth!!.userAgent ?: config.authentication?.userAgent ?: user_agent)
            if (authenticated && authHeaders)
                for ((name, value) in currentAuthHeaders().filter { uri.host.matchesDomain(it.key) }.flatMap { it.value.entries }.associate { it.key to it.value }) request.header(name, value)
            if (authenticated && doApplyCookies) {
                val cookies = renewalPending?.cookieMap?.filter { uri.host.matchesDomain(it.key) }?.flatMap { it.value.entries }?.associate { it.key to it.value }
                    ?: synchronized(_currentCookieMap) { _currentCookieMap.filter { uri.host.matchesDomain(it.key) }.flatMap { it.value.entries }.associate { it.key to it.value } }
                request.header("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
            }
            val remaining = renewalDeadline - System.nanoTime()
            if (remaining <= 0) throw IllegalStateException()
            val client = (_renewalClient ?: _builderTemplate.build()).newBuilder()
                .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
                .callTimeout(java.time.Duration.ofNanos(remaining)).build()
            val prepared = request.build()
            val reply = if (transport != null && _renewalClient == null) transport(prepared, java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(remaining).coerceAtLeast(1).toInt()) else client.newCall(prepared).execute()
            reply.use { response ->
                Logger.i("JSHttpClient", "Authentication renewal [${config.id}] returned HTTP ${response.code}")
                if (response.header("Retry-After") != null || response.code == 429 || response.code == 503) {
                    renewalUnsafeFailure = true
                    val header = response.header("Retry-After")
                    val seconds = header?.toLongOrNull() ?: runCatching { (java.time.ZonedDateTime.parse(header, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() - System.currentTimeMillis()) / 1000 }.getOrNull() ?: if (response.code == 429) 600 else 60
                    if (descriptor.deferAuthRenewal(seconds.coerceIn(1, 86400) * 1000) && _jsClient != null) StatePlugins.instance.saveRefreshedAuth(descriptor)
                }
                val redirect = acceptRedirects && response.code in listOf(301, 302, 303, 307, 308)
                renewalFailed = renewalFailed || (!response.isSuccessful && !redirect)
                if (response.code == 401) renewalUnauthorized = true
                else if (!response.isSuccessful && !redirect) renewalUnsafeFailure = true
                if (consumeCookies && authenticated && response.isSuccessful) {
                    stageRenewalCookies(uri, AuthExchange.cookies(uri, response.headers.toMultimap()))
                }
                if (!isLoggedIn) throw IllegalStateException()
                val buffer = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(4096)
                val stream = response.body?.byteStream() ?: throw IllegalStateException()
                while (true) {
                    val count = stream.read(chunk)
                    if (count < 0) break
                    if (buffer.size() + count > 1024 * 1024) throw IllegalStateException()
                    buffer.write(chunk, 0, count)
                }
                return ManagedHttpClient.Response(response.code, url, response.message, response.headers.toMultimap(),
                    buffer.toByteArray().toResponseBody(response.body?.contentType()))
            }
        } catch (_: Exception) {
            renewalFailed = true
            renewalUnsafeFailure = true
            throw java.io.IOException("Authentication renewal request failed")
        }
    }

    private fun stageRenewalCookies(uri: java.net.URI, changes: List<AuthCookieChange>) {
        if (!doApplyCookies || !doUpdateCookies) return
        val config = _jsConfig ?: _jsClient?.config ?: error("Missing configuration")
        val rules = config.authentication?.cookieRefresh ?: emptyMap()
        require(!AuthCookieRefresh.changesIdentity(rules, uri.host, _auth!!, changes))
        val pending = renewalPending ?: error("Missing authentication attempt")
        val map = HashMap(pending.cookieMap.orEmpty().mapValues { HashMap(it.value) })
        for (change in changes) {
            if (change.path != "/") continue
            val protected = rules.filter { (domain, rule) -> uri.host.matchesDomain(domain) &&
                (change.name in rule.cookies || change.name in rule.identityCookies) }
            if (protected.isNotEmpty() && protected.keys.none { it.equals(change.domain, true) }) continue
            val jar = map.getOrPut(change.domain) { hashMapOf() }
            if (change.value == null) jar.remove(change.name)
            else if (doAllowNewCookies || jar.containsKey(change.name)) jar[change.name] = change.value
        }
        renewalPending = pending.copy(cookieMap = map)
        renewalPendingChanges.addAll(changes)
    }

    private fun approvedRedirectDestination(uri: java.net.URI, auth: SourceAuth): Boolean {
        val config = _jsConfig ?: _jsClient?.config ?: return false
        if (uri.scheme != "https" || uri.port !in listOf(-1, 443) || uri.userInfo != null || uri.fragment != null || !config.isUrlAllowed(uri.toString())) return false
        return config.authentication?.cookieRefresh?.any { (domain, rule) ->
            uri.host.matchesDomain(domain) && AuthCookieRefresh.matchesLogin(_auth!!, auth, domain, rule)
        } == true || config.authentication?.credentials?.values?.any { AuthExchange.approved(it, uri) } == true
    }

    internal fun exchangeAuth(options: AuthExchangeOptions, transport: ((okhttp3.Request, Int) -> okhttp3.Response)? = null): Boolean {
        if (!isAuthRenewalInvocation) return renewAuth { exchangeAuth(options, transport) }
        var stage = "credential resolution"
        return try {
            val config = _jsConfig ?: _jsClient?.config ?: return false
            val descriptor = _authDescriptor ?: return false
            if (renewalFailed) {
                require(renewalUnauthorized && !renewalUnsafeFailure && privateExchangesCompleted == 0)
                renewalFailed = false
            }
            val uri = java.net.URI(options.url)
            require(isLoggedIn && listOfNotNull(options.body, options.json, options.form).size <= 1 && uri.scheme == "https" && uri.userInfo == null && uri.fragment == null && config.isUrlAllowed(options.url))
            val auth = descriptor.getAuth() ?: return false
            val bindings = config.authentication?.credentials ?: emptyMap()
            require(!options.followRedirects || (options.method == "GET" && options.body == null && options.json == null && options.form == null && approvedRedirectDestination(uri, auth)))
            require(options.requireCookieChanges.size <= 32)
            for (required in options.requireCookieChanges) {
                val rule = config.authentication?.cookieRefresh?.get(required.domain) ?: error("Unapproved cookie")
                require(required.name in rule.cookies && required.name !in rule.identityCookies && AuthCookieRefresh.matchesLogin(_auth!!, auth, required.domain, rule))
            }
            val used = mutableMapOf<String, String>()
            require(options.headers.keys.none { it.equals("cookie", true) })
            require(options.body?.contains("{{credential:") != true)
            // Form values follow the JSON string rule: literal text or exactly one credential marker.
            val body = options.json?.let { AuthExchange.substitute(it, auth, bindings, uri, used).toString() }
                ?: options.form?.entries?.joinToString("&") { (name, value) ->
                    java.net.URLEncoder.encode(name, "UTF-8") + "=" + java.net.URLEncoder.encode(AuthExchange.resolve(value, auth, bindings, uri, used), "UTF-8")
                }
                ?: options.body
            require((body?.toByteArray()?.size ?: 0) <= 1024 * 1024)
            val headers = options.headers.mapValues { AuthExchange.resolve(it.value, auth, bindings, uri, used) }.toMutableMap()
            require(headers.keys.map { it.lowercase() }.distinct().size == headers.size && headers.values.none { it.contains('\r') || it.contains('\n') })
            if (options.json != null && headers.keys.none { it.equals("content-type", true) }) headers["Content-Type"] = "application/json"
            if (options.form != null && headers.keys.none { it.equals("content-type", true) }) headers["Content-Type"] = "application/x-www-form-urlencoded"
            stage = "target approval"
            for ((name, store) in options.store) {
                val binding = bindings[name] ?: error("Unknown credential")
                require(AuthExchange.approved(binding, uri))
                store.applyTo?.let { require(binding.kind == "header" && binding.domain.equals(it.domain, true) && binding.name.equals(it.header, true)) }
                require(store.fromJson.size in 1..32 && store.prefix.none { it in "\r\n\u0000" })
                AuthExchange.write(auth, binding, "validation", config, _auth!!)
            }
            for (name in used.keys) AuthExchange.sameSelection(_auth!!, auth, bindings[name]!!)
            stage = "transport"
            val exchangeResponses = mutableListOf<Pair<java.net.URI, List<AuthCookieChange>>>()
            var destination = uri
            var response: ManagedHttpClient.Response? = null
            var redirects = 0
            while (true) {
                if (options.followRedirects) {
                    require(approvedRedirectDestination(destination, descriptor.getAuth() ?: return false))
                    for (name in used.keys) require(AuthExchange.approved(bindings[name]!!, destination))
                }
                val sameOrigin = destination.scheme == uri.scheme && destination.host == uri.host && destination.port == uri.port
                val hopHeaders = if (sameOrigin) headers else headers.filter { (name, _) ->
                    name.lowercase() in listOf("user-agent", "accept", "accept-language") &&
                        options.headers.entries.firstOrNull { it.key.equals(name, true) }?.value?.contains("{{credential:") != true
                }
                val reply = requestAuthRenewal(options.method, destination.toString(), body?.toByteArray(), hopHeaders, true,
                    options.authHeaders ?: doApplyAuthHeaders, consumeCookies = false, acceptRedirects = options.followRedirects, transport = transport)
                if (reply.isOk || (options.followRedirects && reply.code in listOf(301, 302, 303, 307, 308))) {
                    val changes = if (doApplyCookies && doUpdateCookies) AuthExchange.cookies(destination, reply.headers) else emptyList()
                    stageRenewalCookies(destination, changes)
                    exchangeResponses.add(destination to changes)
                }
                if (options.followRedirects && reply.code in listOf(301, 302, 303, 307, 308)) {
                    val location = reply.headers.entries.filter { it.key.equals("location", true) }.flatMap { it.value }.singleOrNull()
                    reply.close()
                    require(location != null && redirects++ < 8 && !renewalUnsafeFailure)
                    destination = destination.resolve(location)
                    require(approvedRedirectDestination(destination, descriptor.getAuth() ?: return false))
                    continue
                }
                response = reply
                break
            }
            response!!.use { response ->
                if (!response.isOk) return false
                stage = "response validation"
                for (name in options.store.keys) require(AuthExchange.approved(bindings[name]!!, destination))
                val bytes = response.body?.bytes() ?: ByteArray(0)
                val json = if (options.store.isEmpty()) null else parsePrivateAuthJson(bytes.toString(Charsets.UTF_8))
                val values = mutableMapOf<String, String>()
                for ((name, store) in options.store) {
                    val value = AuthExchange.field(json!!, store.fromJson)
                    if (value == null) { require(!store.required); continue }
                    values[name] = store.prefix + value
                }
                val changes = exchangeResponses.flatMap { it.second }
                val rules = config.authentication?.cookieRefresh ?: emptyMap()
                for (required in options.requireCookieChanges) {
                    val value = renewalPending?.cookieMap?.get(required.domain)?.get(required.name)
                    require(!value.isNullOrEmpty() && renewalBase?.cookieMap?.get(required.domain)?.get(required.name) != value &&
                        changes.any { it.domain == required.domain && it.name == required.name && it.path == "/" && it.value == value })
                }
                stage = "persistence"
                synchronized(descriptor.authRefreshLock) {
                    require(isLoggedIn && !renewalFailed && System.nanoTime() < renewalDeadline)
                    val expected = descriptor.authEncrypted ?: return false
                    val current = descriptor.getAuth() ?: return false
                    for ((name, value) in used) { AuthExchange.sameSelection(_auth!!, current, bindings[name]!!); require(AuthExchange.read(current, bindings[name]!!) == value) }
                    val base = renewalBase ?: return false
                    val pending = renewalPending ?: return false
                    require(current.cookieMap == base.cookieMap && current.headers == base.headers && current.credentials == base.credentials)
                    var updated = current.copy(cookieSourceSeen = pending.cookieSourceSeen)
                    for ((domain, rule) in rules) {
                        val patches = rule.cookies.mapNotNull { name ->
                            val value = pending.cookieMap?.get(domain)?.get(name)
                            if (value == base.cookieMap?.get(domain)?.get(name)) null else AuthCookieChange(domain, name, value)
                        }
                        updated = AuthCookieRefresh.mergeResponseCookies(rules, domain.trimStart('.'), _auth!!, updated, patches, doAllowNewCookies) ?: updated
                    }
                    for ((origin, issued) in exchangeResponses)
                        updated = AuthExchange.mergeCookies(config, origin, _auth!!, updated, issued, doAllowNewCookies)
                    for ((name, value) in values) {
                        updated = AuthExchange.write(updated, bindings[name]!!, value, config, _auth!!)
                    }
                    val renewed = AuthExchange.renewed(current, updated)
                    if (!renewed) return false
                    require(descriptor.refreshAuth(expected, updated, _authLoginGeneration) {})
                    if (_jsClient != null) StatePlugins.instance.saveRefreshedAuth(descriptor)
                    syncStoredAuthCookies(options.url); syncStoredAuthHeaders()
                    val publicationChanges = renewalPendingChanges.toList() + changes
                    val publicationAuth = updated
                    renewalPublications.add { publishAuthCookies(current, publicationAuth, publicationChanges) }
                    privateExchangesCompleted++; renewalBase = updated; renewalPending = updated
                    renewed
                }
            }
        } catch (_: Exception) { renewalFailed = true; renewalUnsafeFailure = true; Logger.i("JSHttpClient", "Private authentication exchange failed during $stage"); false }
    }

    private fun syncStoredAuthCookies(url: String): Boolean {
        val login = _auth?.takeIf { isLoggedIn } ?: return false
        val descriptor = _authDescriptor ?: return false
        val config = _jsConfig ?: _jsClient?.config ?: return false
        val rules = config.authentication?.cookieRefresh ?: return false
        if (!doApplyCookies || !doUpdateCookies || !url.startsWith("https://") || !config.isUrlAllowed(url)) return false
        synchronized(descriptor.authRefreshLock) {
            val expected = descriptor.authEncrypted ?: return false
            val current = descriptor.getAuth() ?: return false
            val host = java.net.URI(url).host ?: return false
            var renewed = false
            val applied = descriptor.refreshAuth(expected, null, _authLoginGeneration) {
                synchronized(_currentCookieMap) {
                    for ((domain, rule) in rules) {
                        if (!host.matchesDomain(domain) || !AuthCookieRefresh.matchesLogin(login, current, domain, rule)) continue
                        val source = current.cookieMap?.get(domain) ?: continue
                        val target = _currentCookieMap[domain] ?: continue
                        for (name in rule.cookies) {
                            val value = source[name]
                            if (value == null) target.remove(name)
                            else if (doAllowNewCookies || name in target) {
                                renewed = (target[name] != value) || renewed
                                target[name] = value
                            }
                        }
                    }
                }
            }
            return applied && renewed
        }
    }

    private fun publishAuthCookies(before: SourceAuth, updated: SourceAuth, changes: List<AuthCookieChange>) {
        val descriptor = _authDescriptor ?: return
        val config = _jsConfig ?: _jsClient?.config ?: return
        val rules = config.authentication?.cookieRefresh ?: return
        val approved = changes.associateBy { Pair(it.domain, it.name) }.values.filter { change ->
            val rule = rules[change.domain]
            rule != null && change.name in rule.cookies && change.name !in rule.identityCookies &&
                change.path == "/" && change.secure && change.httpOnly &&
                updated.cookieMap?.get(change.domain)?.get(change.name) == change.value &&
                before.cookieMap?.get(change.domain)?.get(change.name) != change.value
        }
        if (approved.isEmpty()) return
        val committed = synchronized(descriptor) {
            if (descriptor.getAuth() != updated) return
            descriptor.authEncrypted ?: return
        }
        try {
            authCookieSource?.applyCookies(config, _auth ?: return, updated, approved) {
                isLoggedIn && descriptor.authEncrypted == committed
            }
        } catch (_: Exception) { }
    }

    private fun persistResponseAuthCookies(url: String, changes: List<AuthCookieChange>) {
        val login = _auth?.takeIf { isLoggedIn } ?: return
        val descriptor = _authDescriptor ?: return
        val config = _jsConfig ?: _jsClient?.config ?: return
        val rules = config.authentication?.cookieRefresh ?: return
        if (!doApplyCookies || !doUpdateCookies || !url.startsWith("https://") || !config.isUrlAllowed(url)) return
        synchronized(descriptor.authRefreshLock) {
            val expected = descriptor.authEncrypted ?: return
            val current = descriptor.getAuth() ?: return
            val host = java.net.URI(url).host ?: return
            val updated = AuthCookieRefresh.mergeResponseCookies(rules, host, login, current, changes, doAllowNewCookies) ?: return
            if (descriptor.refreshAuth(expected, updated, _authLoginGeneration) {
                if (_jsClient != null) StatePlugins.instance.saveRefreshedAuth(descriptor)
            }) publishAuthCookies(current, updated, changes)
        }
    }

    fun resetAuthCookies() {
        _currentCookieMap.clear();
        if(!_auth?.cookieMap.isNullOrEmpty()) {
            for(domainCookies in _auth!!.cookieMap!!)
                _currentCookieMap.put(domainCookies.key, HashMap(domainCookies.value));
        }
        if(!_captcha?.cookieMap.isNullOrEmpty()) {
            for(domainCookies in _captcha!!.cookieMap!!) {
                if(_currentCookieMap.containsKey(domainCookies.key))
                    _currentCookieMap[domainCookies.key]?.putAll(domainCookies.value);
                else
                    _currentCookieMap.put(domainCookies.key, HashMap(domainCookies.value));
            }
        }
    }
    fun clearOtherCookies() {
        _otherCookieMap.clear();
    }

    override fun clone(): ManagedHttpClient {
        val newClient = JSHttpClient(_jsClient, _auth, _captcha, _jsConfig, _authDescriptor, _renewalClient, _authLoginGeneration, authCookieSource);
        newClient.doApplyAuthHeaders = doApplyAuthHeaders
        newClient._currentCookieMap = HashMap(_currentCookieMap.toList().associate { Pair(it.first, HashMap(it.second)) })
        return newClient;
    }

    //TODO: Use this in beforeRequest to remove dup code
    fun applyHeaders(url: Uri, headers: MutableMap<String, String>, applyAuth: Boolean = false, applyOtherCookies: Boolean = false, authHeaders: Boolean? = null) {
        if (applyAuth && _auth != null && !isLoggedIn) return
        if (applyAuth) syncStoredAuthCookies(url.toString())
        val domain = url.host!!.lowercase();
        val auth = _auth;
        if (applyAuth && auth != null && (authHeaders ?: doApplyAuthHeaders)) {
            //TODO: Possibly add doApplyHeaders
            for (header in currentAuthHeaders().filter { domain.matchesDomain(it.key) }.flatMap { it.value.entries })
                headers.put(header.key, header.value);
        }

        if(doApplyCookies && (applyAuth || applyOtherCookies)) {
            val cookiesToApply = hashMapOf<String, String>();
            if(applyOtherCookies)
                synchronized(_otherCookieMap) {
                    for(cookie in _otherCookieMap
                        .filter { domain.matchesDomain(it.key) }
                        .flatMap { it.value.toList() })
                        cookiesToApply[cookie.first] = cookie.second;
                }
            if(applyAuth)
                synchronized(_currentCookieMap) {
                    for(cookie in _currentCookieMap
                        .filter { domain.matchesDomain(it.key) }
                        .flatMap { it.value.toList() })
                        cookiesToApply[cookie.first] = cookie.second;
                };

            if(cookiesToApply.size > 0) {
                val cookieString = cookiesToApply.map { it.key + "=" + it.value }.joinToString("; ");

                val existingCookies = headers["Cookie"];
                if(!existingCookies.isNullOrEmpty())
                    headers.put("Cookie", mergeCookieHeader(existingCookies, cookiesToApply));
                else
                    headers.put("Cookie", cookieString);
            }
        }
    }

    override fun beforeRequest(request: okhttp3.Request): okhttp3.Request {
        if (_auth != null && !isLoggedIn) return request
        syncStoredAuthCookies(request.url.toString())
        val domain = request.url.host.lowercase();
        val auth = _auth;

        val newBuilder = if(auth != null || doApplyCookies)
            request.newBuilder();
        else
            null;
        if (auth != null && (request.tag(com.futo.platformplayer.api.http.ManagedHttpClient.AuthHeadersOption::class.java)?.apply ?: doApplyAuthHeaders)) {
            //TODO: Possibly add doApplyHeaders
            for (header in currentAuthHeaders().filter { domain.matchesDomain(it.key) }.flatMap { it.value.entries })
                newBuilder?.header(header.key, header.value);
        }

        if(doApplyCookies) {
            if (_currentCookieMap.isNotEmpty() || _otherCookieMap.isNotEmpty()) {
                val cookiesToApply = hashMapOf<String, String>();
                synchronized(_currentCookieMap) {
                    for(cookie in _currentCookieMap
                        .filter { domain.matchesDomain(it.key) }
                        .flatMap { it.value.toList() })
                        cookiesToApply[cookie.first] = cookie.second;
                };
                synchronized(_otherCookieMap) {
                    for(cookie in _otherCookieMap
                        .filter { domain.matchesDomain(it.key) }
                        .flatMap { it.value.toList() })
                        cookiesToApply[cookie.first] = cookie.second;
                }

                if(cookiesToApply.size > 0) {
                    val cookieString = cookiesToApply.map { it.key + "=" + it.value }.joinToString("; ");

                    val existingCookies = request.headers["Cookie"];
                    if(!existingCookies.isNullOrEmpty())
                        newBuilder?.header("Cookie", mergeCookieHeader(existingCookies, cookiesToApply));
                    else
                        newBuilder?.header("Cookie", cookieString);
                }
                //printTestCode(request.url, request.body, auth.headers, cookieString, request.headers.filter { !auth.headers.containsKey(it.key) });
            }
        }

        if(_jsClient != null)
            _jsClient.validateUrlOrThrow(request.url.toString());
        else if (_jsConfig != null && !_jsConfig.isUrlAllowed(request.url.toString()))
            throw ScriptImplementationException(_jsConfig, "Attempted to access non-whitelisted url: ${request.url.toString()}\nAdd it to your config");

        return newBuilder?.build() ?: request;
    }

    override fun afterRequest(resp: okhttp3.Response): okhttp3.Response {
        processRequest(resp.request.method, resp.code, Uri.parse(resp.request.url.toString()), resp.headers.toMultimap())
        return resp
    }
    fun processRequest(method: String, responseCode: Int, url: Uri, headers: Map<String, List<String>>) {
        processResponseCookies(method, responseCode, url, headers)
    }
    private fun processResponseCookies(method: String, responseCode: Int, url: Uri, headers: Map<String, List<String>>): Boolean {
        if (_auth != null && !isLoggedIn) return false
        if (doUpdateCookies) {
            val domain = url.host?.lowercase() ?: return false
            val defaultDomain = domain
            val authChanges = mutableListOf<AuthCookieChange>()
            synchronized(_currentCookieMap) {
                synchronized(_otherCookieMap) {
                    for ((key, values) in headers) {
                        if (!key.equals("set-cookie", true)) continue
                        for (header in values) {
                            val fields = header.split(';')
                            val equals = fields[0].indexOf('=')
                            if (equals <= 0) continue
                            val name = fields[0].substring(0, equals).trim()
                            val value = fields[0].substring(equals + 1).trim()
                            val attributes = fields.drop(1).associate {
                                val index = it.indexOf('=')
                                (if (index < 0) it else it.substring(0, index)).trim().lowercase() to
                                    (if (index < 0) "" else it.substring(index + 1).trim())
                            }
                            val scope = attributes["domain"]?.let { ".${it.trimStart('.').lowercase()}" } ?: defaultDomain
                            if (!runCatching { domain.matchesDomain(scope) }.getOrDefault(false)) continue
                            val expired = value.isEmpty() || (attributes["max-age"]?.toLongOrNull()?.let { it <= 0 } == true) ||
                                ("max-age" !in attributes && okhttp3.Cookie.parse(url.toString().toHttpUrl(), header)?.expiresAt?.let { it <= System.currentTimeMillis() } == true)
                            val rules = (_jsConfig ?: _jsClient?.config)?.authentication?.cookieRefresh
                            val protectedCookie = _auth != null && rules?.any { (domainRule, rule) -> domain.matchesDomain(domainRule) &&
                                (name in rule.cookies || name in rule.identityCookies) } == true
                            if (protectedCookie) {
                                if (attributes.containsKey("partitioned")) continue
                                authChanges.addAll(AuthExchange.cookies(java.net.URI(url.toString()), mapOf("Set-Cookie" to listOf(header))))
                                continue
                            }
                            val jar = if (_auth != null || _currentCookieMap.isNotEmpty()) _currentCookieMap else _otherCookieMap
                            val cookies = jar.getOrPut(scope) { hashMapOf() }
                            if (expired) cookies.remove(name)
                            else if (name in cookies || doAllowNewCookies) cookies[name] = value
                        }
                    }
                }
            }
            val rules = (_jsConfig ?: _jsClient?.config)?.authentication?.cookieRefresh
            if (_auth != null && rules != null && AuthCookieRefresh.changesIdentity(rules, domain, _auth, authChanges)) return false
            persistResponseAuthCookies(url.toString(), authChanges)
            syncStoredAuthCookies(url.toString())
        }

        if(_jsClient is DevJSClient) {
            //val peekBody = resp.peekBody(1000 * 1000).string();
            StateDeveloper.instance.addDevHttpExchange(
                StateDeveloper.DevHttpExchange(
                    StateDeveloper.DevHttpRequest(method, url.toString(), mapOf(*headers.map { Pair(it.key, it.value.joinToString(";")) }.toTypedArray()), ""),
                    StateDeveloper.DevHttpRequest("RESP", url.toString(), mapOf(*headers.map { Pair(it.key, it.value.joinToString(";")) }.toTypedArray()), "", responseCode)
                ));
        }
        return true
    }

    companion object {
        // A cookie the plugin set on the request wins over a stored one of the same name, such as YouTube's PREF=hl=en.
        internal fun mergeCookieHeader(existing: String, cookies: Map<String, String>): String {
            val merged = LinkedHashMap(cookies)
            for (part in existing.split(';')) {
                val equals = part.indexOf('=')
                if (equals > 0) merged[part.substring(0, equals).trim()] = part.substring(equals + 1).trim()
            }
            return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }
    }


}