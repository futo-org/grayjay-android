package com.futo.platformplayer

import com.futo.platformplayer.api.media.platforms.js.SourceAuth
import com.futo.platformplayer.api.media.platforms.js.SourcePluginAuthConfig
import com.futo.platformplayer.api.media.platforms.js.SourcePluginConfig
import com.futo.platformplayer.api.media.platforms.js.SourcePluginDescriptor
import com.futo.platformplayer.api.media.platforms.js.internal.AuthCookieRefresh
import com.futo.platformplayer.api.media.platforms.js.internal.AuthCookieChange
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class AuthCookieRefreshTests {
    private val domain = ".example.com"
    private val rules = mapOf(domain to SourcePluginAuthConfig.CookieRefresh(listOf("identity"), listOf("renewable")))
    private fun auth(value: String = "old") = SourceAuth(hashMapOf(domain to hashMapOf("identity" to "account", "renewable" to value)), mapOf(domain to mapOf("Authorization" to "same-header")))
    private fun merge(current: SourceAuth, vararg changes: AuthCookieChange) = AuthCookieRefresh.mergeResponseCookies(rules, "www.example.com", auth(), current, changes.toList(), true)

    @Test fun onlyDeclaredResponseCookiesPersistWithoutChangingOriginalLogin() {
        val login = auth()
        val updated = merge(login, AuthCookieChange(domain, "renewable", "new"), AuthCookieChange(domain, "unrelated", "ignored"))!!
        assertEquals("new", updated.cookieMap!![domain]!!["renewable"])
        assertEquals(login.headers, updated.headers)
        assertEquals("old", login.cookieMap!![domain]!!["renewable"])
        assertFalse(updated.cookieMap!![domain]!!.containsKey("unrelated"))
    }
    @Test fun unrelatedResponseCannotRollBackRenewedOrResurrectDeletedCredentials() {
        val renewed = auth("new")
        assertNull(merge(renewed, AuthCookieChange(domain, "unrelated", "value")))
        val deleted = merge(renewed, AuthCookieChange(domain, "renewable", null))!!
        assertFalse(deleted.cookieMap!![domain]!!.containsKey("renewable"))
        assertNull(merge(deleted, AuthCookieChange(domain, "unrelated", "value")))
    }
    @Test fun accountSwitchRejectsEntireResponseCredentialPatch() {
        assertNull(merge(auth(), AuthCookieChange(domain, "identity", "other-account"), AuthCookieChange(domain, "renewable", "other-token")))
        val other = SourceAuth(hashMapOf(domain to hashMapOf("identity" to "other-account", "renewable" to "other-token")))
        assertNull(merge(other, AuthCookieChange(domain, "renewable", "new")))
    }
    @Test fun exactCookieScopeAndNewCookieFlagAreRespected() {
        assertNull(merge(auth(), AuthCookieChange("www.example.com", "renewable", "host-only")))
        assertNull(merge(auth(), AuthCookieChange(domain, "renewable", "path-only", "/api")))
        val noToken = SourceAuth(hashMapOf(domain to hashMapOf("identity" to "account")))
        assertNull(AuthCookieRefresh.mergeResponseCookies(rules, "www.example.com", noToken, noToken, listOf(AuthCookieChange(domain, "renewable", "new")), false))
    }
    @Test fun renewalBackoffSurvivesReloadAndCannotBeShortened() {
        val descriptor = SourcePluginDescriptor(SourcePluginConfig(name = "backoff"))
        assertTrue(descriptor.deferAuthRenewal(600000))
        val deadline = descriptor.authRenewalNotBefore
        val restored = Json.decodeFromString<SourcePluginDescriptor>(Json.encodeToString(descriptor))
        assertEquals(deadline, restored.authRenewalNotBefore)
        assertFalse(restored.deferAuthRenewal(1000))
        assertEquals(deadline, restored.authRenewalNotBefore)
    }

}
