package com.futo.platformplayer

import android.media.AudioManager
import com.futo.platformplayer.services.AudioFocusResume
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioFocusResumeTests {
    @Test
    fun `call pause resumes after a long ring when the setting has a time limit`() {
        assertTrue(AudioFocusResume.shouldResume(AudioFocusResume.WITHIN_10_SECONDS, 45_000, lossFromCall = true))
        assertTrue(AudioFocusResume.shouldResume(AudioFocusResume.WITHIN_30_SECONDS, 300_000, lossFromCall = true))
    }

    @Test
    fun `non-call pause keeps the time limit`() {
        assertTrue(AudioFocusResume.shouldResume(AudioFocusResume.WITHIN_10_SECONDS, 3_000, lossFromCall = false))
        assertFalse(AudioFocusResume.shouldResume(AudioFocusResume.WITHIN_10_SECONDS, 10_000, lossFromCall = false))
        assertTrue(AudioFocusResume.shouldResume(AudioFocusResume.WITHIN_30_SECONDS, 29_999, lossFromCall = false))
        assertFalse(AudioFocusResume.shouldResume(AudioFocusResume.WITHIN_30_SECONDS, 30_000, lossFromCall = false))
    }

    @Test
    fun `never and always settings ignore the call`() {
        assertFalse(AudioFocusResume.shouldResume(AudioFocusResume.NEVER, 1_000, lossFromCall = true))
        assertTrue(AudioFocusResume.shouldResume(AudioFocusResume.ALWAYS, 600_000, lossFromCall = false))
    }

    @Test
    fun `ringing and active call modes count as a call`() {
        assertTrue(AudioFocusResume.isCallMode(AudioManager.MODE_RINGTONE))
        assertTrue(AudioFocusResume.isCallMode(AudioManager.MODE_IN_CALL))
        assertTrue(AudioFocusResume.isCallMode(AudioManager.MODE_IN_COMMUNICATION))
        assertTrue(AudioFocusResume.isCallMode(AudioManager.MODE_CALL_SCREENING))
        assertFalse(AudioFocusResume.isCallMode(AudioManager.MODE_NORMAL))
    }
}
