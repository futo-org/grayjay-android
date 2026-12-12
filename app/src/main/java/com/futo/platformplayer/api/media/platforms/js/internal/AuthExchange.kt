package com.futo.platformplayer.api.media.platforms.js.internal

import okhttp3.HttpUrl.Companion.toHttpUrl

import com.futo.platformplayer.api.media.platforms.js.SourceAuth
import com.futo.platformplayer.api.media.platforms.js.SourcePluginAuthConfig
import com.futo.platformplayer.api.media.platforms.js.SourcePluginConfig
import com.futo.platformplayer.matchesDomain
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.net.URI

@Serializable
internal data class AuthExchangeOptions(val url: String, val method: String = "POST", val authHeaders: Boolean? = null,
    val headers: Map<String, String> = emptyMap(), val body: String? = null, val json: JsonElement? = null, val form: Map<String, String>? = null,
    val store: Map<String, AuthExchangeStore> = emptyMap(), val impersonateTarget: String? = null, val useBuiltInHeaders: Boolean? = null,
    val followRedirects: Boolean = false, val requireCookieChanges: List<AuthRequiredCookie> = emptyList())
@Serializable
internal data class AuthRequiredCookie(val domain: String, val name: String)
@Serializable
internal data class AuthExchangeStore(val fromJson: List<String>, val prefix: String = "", val required: Boolean = false, val applyTo: AuthApplyTo? = null)
@Serializable
internal data class AuthApplyTo(val header: String, val domain: String)

internal object AuthExchange {
    fun options(text: String): AuthExchangeOptions { require(text.length <= 1024 * 1024); return Json.decodeFromString(AuthExchangeOptions.serializer(), text) }
    fun authHeaders(options: Map<String, Any?>?): Boolean? {
        if (options?.containsKey("authHeaders") != true) return null
        return options["authHeaders"] as? Boolean ?: error("authHeaders must be a boolean")
    }
    private const val marker = "{{credential:"
    fun approved(binding: SourcePluginAuthConfig.CredentialBinding, uri: URI): Boolean = binding.exchangeUrls.any {
        runCatching { val target = URI(it); target.scheme == "https" && target.userInfo == null && target.fragment == null && target.normalize().toASCIIString() == uri.normalize().toASCIIString() }.getOrDefault(false)
    }
    private fun cookieDomain(auth: SourceAuth, domain: String): Map<String, String> = (auth.cookieMap ?: emptyMap()).filter { it.key.equals(domain, true) }.values.single()
    fun cookieName(auth: SourceAuth, binding: SourcePluginAuthConfig.CredentialBinding): String {
        val template = binding.nameTemplate
        if (template == null) { require(binding.name.isNotEmpty() && binding.name.none { it in "*?\r\n" }); return binding.name }
        require(binding.kind == "cookie" && binding.name.isEmpty() && binding.selectors.isNotEmpty())
        val cookies = cookieDomain(auth, binding.domain)
        val seen = mutableSetOf<String>()
        val pattern = Regex("\\{([A-Za-z0-9_]+)\\}")
        require(pattern.replace(template, "").none { it == '{' || it == '}' })
        val name = pattern.replace(template) { match ->
            val key = match.groupValues[1]; val selector = binding.selectors[key] ?: error("Missing selector")
            seen.add(key); cookies[selector]?.takeIf { it.isNotEmpty() } ?: error("Missing selected account")
        }
        require(seen.size == binding.selectors.size && name.length in 1..4096 && name.none { it in "\r\n;" })
        return name
    }
    fun sameSelection(login: SourceAuth, current: SourceAuth, binding: SourcePluginAuthConfig.CredentialBinding) {
        if (binding.nameTemplate == null) return
        val original = cookieDomain(login, binding.domain); val latest = cookieDomain(current, binding.domain)
        binding.selectors.values.forEach { require(original[it] != null && original[it] == latest[it]) }
    }
    fun read(auth: SourceAuth, binding: SourcePluginAuthConfig.CredentialBinding): String {
        val name = if (binding.kind == "cookie") cookieName(auth, binding) else binding.name
        require(name.isNotEmpty() && (binding.kind == "cookie" || name.none { it in "*?\r\n" }))
        if (binding.kind == "secret") return auth.credentials[name]?.takeIf { it.isNotEmpty() } ?: error("Missing credential")
        if (binding.kind == "cookie") return cookieDomain(auth, binding.domain)[name]?.takeIf { it.isNotEmpty() } ?: error("Missing credential")
        require(binding.kind == "header")
        val headers = auth.headers.filter { it.key.equals(binding.domain, true) }.values.single()
        return headers.filter { it.key.equals(name, true) }.values.single().also { require(it.isNotEmpty()) }
    }
    fun resolve(text: String, auth: SourceAuth, bindings: Map<String, SourcePluginAuthConfig.CredentialBinding>, uri: URI, used: MutableMap<String, String>): String {
        if (!text.contains(marker)) return text
        require(text.startsWith(marker) && text.endsWith("}}"))
        val name = text.substring(marker.length, text.length - 2)
        val binding = bindings[name] ?: error("Unknown credential")
        require(approved(binding, uri))
        return read(auth, binding).also { require(it.length in 1..65536); used[name] = it }
    }
    fun substitute(node: JsonElement, auth: SourceAuth, bindings: Map<String, SourcePluginAuthConfig.CredentialBinding>, uri: URI, used: MutableMap<String, String>): JsonElement = when(node) {
        is JsonObject -> JsonObject(node.mapValues { substitute(it.value, auth, bindings, uri, used) })
        is JsonArray -> JsonArray(node.map { substitute(it, auth, bindings, uri, used) })
        is JsonPrimitive -> if(node.isString) JsonPrimitive(resolve(node.content, auth, bindings, uri, used)) else node
    }
    fun field(root: JsonElement, path: List<String>): String? {
        require(path.size in 1..32)
        var node = root
        for (part in path) node = when(node) {
            is JsonObject -> node[part] ?: return null
            is JsonArray -> node.getOrNull(part.toIntOrNull() ?: return null) ?: return null
            else -> return null
        }
        if (node == JsonNull) return null
        require(node is JsonPrimitive && node.isString && node.content.length in 1..65536)
        return node.content
    }
    fun write(auth: SourceAuth, binding: SourcePluginAuthConfig.CredentialBinding, value: String, config: SourcePluginConfig, login: SourceAuth): SourceAuth {
        require(value.length in 1..65536 && value.none { it in "\r\n\u0000" })
        require(binding.kind == "cookie" || (binding.name.isNotEmpty() && binding.name.none { it in "*?\r\n" }))
        if (binding.kind == "secret") return auth.copy(credentials = auth.credentials + (binding.name to value))
        if (binding.kind == "cookie") {
            sameSelection(login, auth, binding)
            val name = cookieName(auth, binding)
            val rule = config.authentication?.cookieRefresh?.get(binding.domain)
            val protectedSelector = config.authentication?.credentials?.values?.any { it.kind == "cookie" && it.domain.equals(binding.domain, true) && name in it.selectors.values } == true
            require(cookieDomain(auth, binding.domain).containsKey(name) && !protectedSelector && rule?.identityCookies?.contains(name) != true && value.none { it in ";," })
            val cookies = HashMap(auth.cookieMap!!.mapValues { HashMap(it.value) }); val domain = cookies.keys.single { it.equals(binding.domain, true) }; cookies[domain]!![name] = value
            return auth.copy(cookieMap = cookies)
        }
        require(binding.kind == "header" && binding.domain.isNotEmpty() && config.isUrlAllowed("https://${binding.domain.trimStart('.')}/") &&
            binding.name.matches(Regex("^[!#$%&'*+.^_`|~0-9A-Za-z-]+$")) && binding.name.lowercase() !in listOf("cookie", "set-cookie", "host", "content-length", "connection"))
        val domains = auth.headers.keys.filter { it.equals(binding.domain, true) }; require(domains.size <= 1)
        val domain = domains.singleOrNull() ?: binding.domain
        val headers = auth.headers[domain]?.toMutableMap() ?: mutableMapOf()
        val names = headers.keys.filter { it.equals(binding.name, true) }; require(names.size <= 1)
        headers[names.singleOrNull() ?: binding.name] = value
        return auth.copy(headers = auth.headers + (domain to headers))
    }
    fun mergeCookies(config: SourcePluginConfig, uri: URI, login: SourceAuth, current: SourceAuth, changes: List<AuthCookieChange>, allowNew: Boolean): SourceAuth {
        var updated = AuthCookieRefresh.mergeResponseCookies(config.authentication?.cookieRefresh ?: emptyMap(), uri.host, login, current, changes, allowNew) ?: current
        for (binding in config.authentication?.credentials?.values ?: emptyList()) {
            if (binding.kind != "cookie" || !uri.host.matchesDomain(binding.domain) || !approved(binding, uri)) continue
            sameSelection(login, current, binding)
            val name = cookieName(current, binding)
            val patch = changes.lastOrNull { it.domain.equals(binding.domain, true) && it.name == name && it.path == "/" } ?: continue
            write(updated, binding, "validation", config, login)
            if (patch.value == null) {
                val cookies = HashMap(updated.cookieMap!!.mapValues { HashMap(it.value) }); val domain = cookies.keys.single { it.equals(binding.domain, true) }; cookies[domain]!!.remove(name)
                updated = updated.copy(cookieMap = cookies)
            } else updated = write(updated, binding, patch.value, config, login)
        }
        return updated
    }
    fun renewed(before: SourceAuth, after: SourceAuth): Boolean {
        fun newValues(old: Map<String, Map<String, String>>?, latest: Map<String, Map<String, String>>?): Boolean = latest?.any { (domain, fields) -> fields.any { (name, value) -> value.isNotEmpty() && old?.get(domain)?.get(name) != value } } == true
        return newValues(before.cookieMap, after.cookieMap) || newValues(before.headers, after.headers) || after.credentials.any { it.value.isNotEmpty() && before.credentials[it.key] != it.value }
    }
    fun cookies(uri: URI, headers: Map<String, List<String>>): List<AuthCookieChange> = buildList {
        for (raw in headers.filterKeys { it.equals("set-cookie", true) }.values.flatten()) {
            val fields = raw.split(';'); val equal = fields[0].indexOf('='); if(equal <= 0) continue
            val attrs = fields.drop(1).associate { it.substringBefore('=').trim().lowercase() to it.substringAfter('=', "").trim() }
            if (attrs.containsKey("partitioned")) continue
            val domain = attrs["domain"]?.let { ".${it.trimStart('.').lowercase()}" } ?: uri.host
            if (!uri.host.matchesDomain(domain)) continue
            val value = fields[0].substring(equal + 1).trim()
            val expired = value.isEmpty() || (attrs["max-age"]?.toLongOrNull()?.let { it <= 0 } == true) ||
                (!attrs.containsKey("max-age") && attrs["expires"]?.let { runCatching { java.time.ZonedDateTime.parse(it, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() <= System.currentTimeMillis() }.getOrDefault(false) } == true)
            val path = attrs["path"] ?: uri.path.substring(0, uri.path.lastIndexOf('/').coerceAtLeast(0))
            val parsed = okhttp3.Cookie.parse((uri.toString()).toHttpUrl(), raw)
            add(AuthCookieChange(domain, fields[0].substring(0,equal).trim(), if(expired) null else value, path.ifEmpty { "/" },
                attrs.containsKey("secure"), attrs.containsKey("httponly"),
                if (expired) 0L else parsed?.takeIf { it.persistent }?.expiresAt,
                attrs["samesite"]?.takeIf { it.lowercase() in listOf("strict", "lax", "none") }))
        }
    }
}

internal fun parsePrivateAuthJson(text: String): JsonElement {
    val reader = android.util.JsonReader(java.io.StringReader(text))
    fun value(depth: Int): JsonElement {
        require(depth <= 32)
        return when(reader.peek()) {
            android.util.JsonToken.BEGIN_OBJECT -> {
                val map = linkedMapOf<String, JsonElement>(); reader.beginObject()
                while(reader.hasNext()) { val key = reader.nextName(); require(!map.containsKey(key)); map[key] = value(depth + 1) }
                reader.endObject(); JsonObject(map)
            }
            android.util.JsonToken.BEGIN_ARRAY -> { val values = mutableListOf<JsonElement>(); reader.beginArray(); while(reader.hasNext()) values.add(value(depth + 1)); reader.endArray(); JsonArray(values) }
            android.util.JsonToken.STRING -> JsonPrimitive(reader.nextString())
            android.util.JsonToken.NUMBER -> Json.parseToJsonElement(reader.nextString())
            android.util.JsonToken.BOOLEAN -> JsonPrimitive(reader.nextBoolean())
            android.util.JsonToken.NULL -> { reader.nextNull(); JsonNull }
            else -> error("Invalid JSON")
        }
    }
    reader.use { val result = value(0); require(reader.peek() == android.util.JsonToken.END_DOCUMENT); return result }
}
