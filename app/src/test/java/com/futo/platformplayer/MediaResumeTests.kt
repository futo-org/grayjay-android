package com.futo.platformplayer

import com.futo.platformplayer.services.MediaResume
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaResumeTests {
    @Test
    fun `paused item resumes at its position`() {
        assertEquals(95_000L, MediaResume.getResumePosition(95_000, 213_000))
    }

    @Test
    fun `ended item starts again from the start`() {
        assertEquals(0L, MediaResume.getResumePosition(213_000, 213_000))
        assertEquals(0L, MediaResume.getResumePosition(211_500, 213_000))
    }

    @Test
    fun `unknown duration keeps the position`() {
        assertEquals(95_000L, MediaResume.getResumePosition(95_000, 0))
        assertEquals(0L, MediaResume.getResumePosition(-1, 0))
    }
}
