package com.futo.platformplayer

import com.futo.platformplayer.api.media.platforms.js.SourcePluginConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginMinAppVersionTests {
    private fun config(minAppVersion: String?): SourcePluginConfig {
        val field = if (minAppVersion != null) ", \"minAppVersion\": $minAppVersion" else "";
        return SourcePluginConfig.fromJson("{\"name\": \"Test\", \"id\": \"test\", \"version\": 2$field}");
    }

    @Test fun missingFieldIsSupported() {
        val c = config(null);
        assertNull(c.getRequiredAppVersion());
        assertTrue(c.isSupportedByApp());
    }

    @Test fun otherPlatformOnlyIsSupported() {
        val c = config("{\"desktop\": 999999}");
        assertNull(c.getRequiredAppVersion());
        assertTrue(c.isSupportedByApp());
    }

    @Test fun sameVersionIsSupported() {
        val c = config("{\"android\": 413}");
        assertEquals(413, c.getRequiredAppVersion());
        assertTrue(c.isSupportedByApp(413));
        assertTrue(c.isSupportedByApp(414));
    }

    @Test fun olderAppIsNotSupported() {
        val c = config("{\"android\": 413, \"desktop\": 1}");
        assertFalse(c.isSupportedByApp(412));
    }

    @Test fun debugBuildIsAlwaysSupported() {
        if (BuildConfig.VERSION_CODE != 1)
            return;
        assertTrue(config("{\"android\": 999999}").isSupportedByApp());
    }
}
