package com.futo.platformplayer.api.media.platforms.js.internal

import com.futo.platformplayer.api.media.platforms.js.SourceAuth
import com.futo.platformplayer.api.media.platforms.js.SourcePluginConfig
import java.net.URI

internal object AuthLoginCookies {
    private fun identityCapture(config: SourcePluginConfig, captured: SourceAuth, byHost: Map<String, Map<String, String>>, domain: String): Map<String, String>? {
        val rule = config.authentication?.cookieRefresh?.get(domain) ?: return null
        if (rule.identityCookies.isEmpty() || rule.identityCookies.any { it.isEmpty() }) return null
        fun complete(cookies: Map<String, String>?) = cookies != null && rule.identityCookies.all { !cookies[it].isNullOrEmpty() }
        captured.cookieMap?.get(domain)?.let { if (complete(it)) return it }
        if (!domain.startsWith('.')) byHost[domain]?.let { if (complete(it)) return it }
        return null
    }

    fun snapshotDomains(config: SourcePluginConfig, captured: SourceAuth, byHost: Map<String, Map<String, String>>): Set<String> =
        config.authentication?.cookieRefresh?.keys.orEmpty().filter { domain ->
            val host = domain.removePrefix(".")
            val uri = runCatching { URI("https://$host/") }.getOrNull()
            uri != null && uri.host == host && uri.rawUserInfo == null && uri.port == -1 &&
                config.isUrlAllowed(uri.toString()) && identityCapture(config, captured, byHost, domain) != null
        }.toSet()

    fun enrich(config: SourcePluginConfig, captured: SourceAuth, snapshot: SourceAuth?, byHost: Map<String, Map<String, String>>): SourceAuth {
        val cookies = HashMap(captured.cookieMap.orEmpty().mapValues { HashMap(it.value) })
        if (snapshot?.cookieMap == null) return captured.copy(cookieMap = cookies)
        val validated = hashSetOf<String>()
        val policy = config.authentication!!
        for (domain in snapshotDomains(config, captured, byHost)) {
            val original = identityCapture(config, captured, byHost, domain) ?: continue
            val source = snapshot.cookieMap[domain] ?: continue
            val rule = policy.cookieRefresh!![domain]!!
            if (!rule.identityCookies.all { source[it] == original[it] }) continue
            validated.add(domain)
            val target = cookies.getOrPut(domain) { hashMapOf() }
            for ((name, value) in source) if (name.isNotEmpty() && value.isNotEmpty() &&
                (!policy.cookiesExclOthers || policy.cookiesToFind?.contains(name) == true)) target[name] = value
        }
        for (host in validated.filter { !it.startsWith('.') })
            for (parent in validated.filter { it.startsWith('.') && host.endsWith(it, ignoreCase = true) })
                for ((name, value) in snapshot.cookieMap[host].orEmpty())
                    if (!snapshot.cookieMap[parent].orEmpty().containsKey(name) &&
                        cookies[parent]?.get(name) == value && cookies[host]?.get(name) == value) cookies[parent]?.remove(name)
        return captured.copy(cookieMap = cookies)
    }
}
