package com.futo.platformplayer

import com.futo.platformplayer.api.media.platforms.js.SourceAuth
import com.futo.platformplayer.api.media.platforms.js.SourcePluginAuthConfig
import com.futo.platformplayer.api.media.platforms.js.SourcePluginConfig
import com.futo.platformplayer.api.media.platforms.js.internal.AuthLoginCookies
import org.junit.Assert.*
import org.junit.Test

class AuthLoginCookieScopesDeviceTests {
    private val parent = ".example.com"
    private val host = "accounts.example.com"
    private fun config(exclusive: Boolean = false) = SourcePluginConfig(name = "Login scopes", allowUrls = listOf("example.com", host), authentication = SourcePluginAuthConfig(
        loginUrl = "https://$host/", cookiesExclOthers = exclusive, cookiesToFind = listOf("identity"), cookieRefresh = mapOf(
            parent to SourcePluginAuthConfig.CookieRefresh(listOf("identity"), listOf("renewable")),
            host to SourcePluginAuthConfig.CookieRefresh(listOf("__Host-session"), listOf("LSID", "__Host-GAPS")))))
    private fun captured() = SourceAuth(hashMapOf(parent to hashMapOf("identity" to "account", "__Host-session" to "host-account", "LSID" to "host-secret", "legacy" to "retained")), mapOf(parent to mapOf("Authorization" to "captured-header")))
    private fun snapshot() = SourceAuth(hashMapOf(parent to hashMapOf("identity" to "account", "SID" to "first-party"),
        host to hashMapOf("__Host-session" to "host-account", "LSID" to "host-secret", "__Host-GAPS" to "host-proof")), mapOf(parent to mapOf("Authorization" to "untrusted-header")))
    private fun observed() = mapOf(host to mapOf("__Host-session" to "host-account", "LSID" to "host-secret"))

    @Test fun exactHostCredentialsRemainHostOnlyAndHeadersStayCaptured() {
        val result = AuthLoginCookies.enrich(config(), captured(), snapshot(), observed())
        assertEquals("first-party", result.cookieMap!![parent]!!["SID"])
        assertEquals("host-secret", result.cookieMap[host]!!["LSID"])
        assertEquals("host-proof", result.cookieMap[host]!!["__Host-GAPS"])
        assertFalse(result.cookieMap[parent]!!.containsKey("LSID"))
        assertFalse(result.cookieMap[parent]!!.containsKey("__Host-session"))
        assertEquals("retained", result.cookieMap[parent]!!["legacy"])
        assertEquals("captured-header", result.headers[parent]!!["Authorization"])
    }
    @Test fun exactHostNeedsObservedMatchingIdentity() {
        for (byHost in listOf(emptyMap(), mapOf(host to mapOf("__Host-session" to "other"))))
            assertFalse(AuthLoginCookies.enrich(config(), captured(), snapshot(), byHost).cookieMap!!.containsKey(host))
    }
    @Test fun browserHostAccountMismatchCannotImportSessionCookies() {
        val browser = snapshot(); browser.cookieMap!![host]!!["__Host-session"] = "other"
        assertFalse(AuthLoginCookies.enrich(config(), captured(), browser, observed()).cookieMap!!.containsKey(host))
    }
    @Test fun parentCookieWithSameNameIsPreservedAtItsOwnScope() {
        val browser = snapshot(); browser.cookieMap!![parent]!!["LSID"] = "parent-secret"
        val result = AuthLoginCookies.enrich(config(), captured(), browser, observed())
        assertEquals("parent-secret", result.cookieMap!![parent]!!["LSID"])
        assertEquals("host-secret", result.cookieMap[host]!!["LSID"])
    }
    @Test fun exclusiveCaptureDoesNotBroadenCookieSelection() {
        val result = AuthLoginCookies.enrich(config(true), captured(), snapshot(), observed())
        assertFalse(result.cookieMap!![parent]!!.containsKey("SID"))
        assertFalse(result.cookieMap[host]!!.containsKey("__Host-GAPS"))
    }
    @Test fun unsupportedSnapshotRetainsCapturedLogin() {
        val result = AuthLoginCookies.enrich(config(), captured(), null, observed())
        assertEquals("retained", result.cookieMap!![parent]!!["legacy"])
        assertFalse(result.cookieMap.containsKey(host))
    }
}
