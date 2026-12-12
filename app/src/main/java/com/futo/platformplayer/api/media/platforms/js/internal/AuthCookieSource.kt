package com.futo.platformplayer.api.media.platforms.js.internal

import android.webkit.CookieManager
import android.os.Handler
import android.os.Looper
import com.futo.platformplayer.api.media.platforms.js.SourcePluginConfig
import androidx.webkit.CookieManagerCompat
import androidx.webkit.WebViewFeature
import com.futo.platformplayer.api.media.platforms.js.SourceAuth
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl

fun interface AuthCookieSource {
    fun readCookies(domains: Set<String>): SourceAuth?
    fun applyCookies(config: SourcePluginConfig, login: SourceAuth, updated: SourceAuth,
                     changes: List<AuthCookieChange>, isCurrent: () -> Boolean): Boolean = false
}

internal object WebViewAuthCookieSource : AuthCookieSource {
    internal fun nativeCookieScope(host: String, raw: String): String = raw.split(';').drop(1)
        .firstOrNull { it.trim().substringBefore('=').equals("domain", true) }
        ?.substringAfter('=')?.trim()?.lowercase() ?: host.lowercase()

    override fun applyCookies(config: SourcePluginConfig, login: SourceAuth, updated: SourceAuth,
                              changes: List<AuthCookieChange>, isCurrent: () -> Boolean): Boolean {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.GET_COOKIE_INFO)) return false
        val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)
        val done = java.util.concurrent.CountDownLatch(1)
        var applied = false
        val operation = Runnable {
            try {
                val rules = config.authentication?.cookieRefresh ?: return@Runnable
                val manager = CookieManager.getInstance()
                for (change in changes) {
                    if (cancelled.get() || !isCurrent()) return@Runnable
                    val rule = rules[change.domain] ?: continue
                    if (!change.secure || !change.httpOnly || change.path != "/" || change.name !in rule.cookies ||
                        change.name in rule.identityCookies || updated.cookieMap?.get(change.domain)?.get(change.name) != change.value) continue
                    val snapshot = readCookies(setOf(change.domain)) ?: continue
                    if (!AuthCookieRefresh.matchesLogin(login, snapshot, change.domain, rule) ||
                        !AuthCookieRefresh.matchesLogin(login, updated, change.domain, rule)) continue
                    val url = "https://${change.domain.trimStart('.')}/"
                    if (change.value == null) {
                        val existing = CookieManagerCompat.getCookieInfo(manager, url).mapNotNull { raw ->
                            val scope = nativeCookieScope(url.toHttpUrl().host, raw)
                            Cookie.parse(url.toHttpUrl(), raw)?.takeIf { scope == change.domain }
                        }.singleOrNull { it.name == change.name && it.domain == change.domain.trimStart('.') && it.path == "/" } ?: continue
                        if (!existing.secure || !existing.httpOnly) continue
                    }
                    if (cancelled.get() || !isCurrent()) return@Runnable
                    val cookie = Cookie.Builder().name(change.name).value(change.value ?: "")
                        .path("/").secure().httpOnly()
                    if (change.domain.startsWith('.')) cookie.domain(change.domain.trimStart('.'))
                    else cookie.hostOnlyDomain(change.domain)
                    change.expiresAt?.let { cookie.expiresAt(it) }
                    val raw = cookie.build().toString() + (change.sameSite?.let { "; SameSite=$it" } ?: "")
                    manager.setCookie(url, raw)
                    applied = true
                }
                if (applied) manager.flush()
            } catch (_: Exception) { }
            finally { done.countDown() }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) operation.run()
        else {
            if (!Handler(Looper.getMainLooper()).post(operation)) return false
            if (!done.await(2, java.util.concurrent.TimeUnit.SECONDS)) { cancelled.set(true); return false }
        }
        return applied
    }

    override fun readCookies(domains: Set<String>): SourceAuth? {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.GET_COOKIE_INFO)) return null
        val manager = CookieManager.getInstance()
        val map = hashMapOf<String, HashMap<String, String>>()
        for (domain in domains) {
            val url = ("https://" + domain.trimStart('.') + "/").toHttpUrl()
            val values = hashMapOf<String, String>()
            var ambiguous = false
            for (raw in CookieManagerCompat.getCookieInfo(manager, url.toString())) {
                val cookie = Cookie.parse(url, raw) ?: continue
                val attributes = raw.split(';').drop(1).map { it.trim() }
                val scope = nativeCookieScope(url.host, raw)
                if (scope != domain || cookie.path != "/" || cookie.expiresAt <= System.currentTimeMillis() ||
                    attributes.any { it.substringBefore('=').equals("partitioned", true) }) continue
                if (values.put(cookie.name, cookie.value) != null) ambiguous = true
            }
            if (!ambiguous) map[domain] = values
        }
        return SourceAuth(map)
    }
}
