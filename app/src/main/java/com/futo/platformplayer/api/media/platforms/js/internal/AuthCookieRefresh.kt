package com.futo.platformplayer.api.media.platforms.js.internal

import com.futo.platformplayer.api.media.platforms.js.SourceAuth
import com.futo.platformplayer.api.media.platforms.js.SourcePluginAuthConfig
import com.futo.platformplayer.matchesDomain

data class AuthCookieChange(val domain: String, val name: String, val value: String?, val path: String = "/",
    val secure: Boolean = false, val httpOnly: Boolean = false, val expiresAt: Long? = null, val sameSite: String? = null) {
    override fun toString() = "AuthCookieChange(credentials=redacted)"
}

internal object AuthCookieRefresh {
    fun changesIdentity(rules: Map<String, SourcePluginAuthConfig.CookieRefresh>, host: String, login: SourceAuth, changes: List<AuthCookieChange>): Boolean =
        rules.any { (domain, rule) -> host.matchesDomain(domain) && changes.any {
            it.domain.equals(domain, true) && it.path == "/" && it.name in rule.identityCookies && it.value != login.cookieMap?.get(domain)?.get(it.name)
        } }

    fun matchesLogin(login: SourceAuth, current: SourceAuth, domain: String, rule: SourcePluginAuthConfig.CookieRefresh): Boolean {
        val original = login.cookieMap?.get(domain) ?: return false
        val cookies = current.cookieMap?.get(domain) ?: return false
        return rule.identityCookies.isNotEmpty() && rule.identityCookies.all { !original[it].isNullOrEmpty() && cookies[it] == original[it] }
    }

    fun mergeCookieSource(rules: Map<String, SourcePluginAuthConfig.CookieRefresh>, host: String,
                        login: SourceAuth, current: SourceAuth, snapshot: SourceAuth): Pair<SourceAuth, Boolean>? {
        val changes = mutableListOf<AuthCookieChange>()
        val seen = current.cookieSourceSeen.mapValues { HashMap(it.value) }.toMutableMap()
        var observed = false
        for ((domain, rule) in rules) {
            if (!host.matchesDomain(domain) || !matchesLogin(login, current, domain, rule) ||
                !matchesLogin(login, snapshot, domain, rule)) continue
            val checkpoint = seen.getOrPut(domain) { hashMapOf() }
            for (name in rule.cookies) {
                val value = snapshot.cookieMap?.get(domain)?.get(name)?.takeIf { it.isNotEmpty() } ?: continue
                val hash = java.security.MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02X".format(it) }
                if (checkpoint[name] == hash) continue
                checkpoint[name] = hash
                observed = true
                changes.add(AuthCookieChange(domain, name, value))
            }
        }
        if (!observed) return null
        val updated = mergeResponseCookies(rules, host, login, current, changes, true)
        return Pair((updated ?: current).copy(cookieSourceSeen = seen), updated != null)
    }

    fun mergeResponseCookies(rules: Map<String, SourcePluginAuthConfig.CookieRefresh>, host: String,
                             login: SourceAuth, current: SourceAuth, changes: List<AuthCookieChange>, allowNew: Boolean): SourceAuth? {
        val patches = hashMapOf<String, HashMap<String, String?>>()
        for ((domain, rule) in rules) {
            if (domain.isEmpty() || !host.matchesDomain(domain) || !matchesLogin(login, current, domain, rule) ||
                rule.identityCookies.any { it.isEmpty() } || rule.cookies.any { it.isEmpty() || it in rule.identityCookies }) continue
            val existing = current.cookieMap!![domain]!!
            val supplied = changes.filter { it.domain.equals(domain, true) && it.path == "/" }
            if (supplied.any { it.name in rule.identityCookies && it.value != existing[it.name] }) continue
            for (cookie in supplied.associateBy { it.name }.values) {
                if (cookie.name !in rule.cookies || (!allowNew && cookie.name !in existing)) continue
                val value = cookie.value?.takeIf { it.isNotEmpty() }
                if (value == existing[cookie.name]) continue
                patches.getOrPut(domain) { hashMapOf() }[cookie.name] = value
            }
        }
        if (patches.isEmpty()) return null
        val cookies = HashMap(current.cookieMap!!.mapValues { HashMap(it.value) })
        for ((domain, values) in patches) for ((name, value) in values)
            if (value == null) cookies[domain]!!.remove(name) else cookies[domain]!![name] = value
        return current.copy(cookieMap = cookies)
    }
}
