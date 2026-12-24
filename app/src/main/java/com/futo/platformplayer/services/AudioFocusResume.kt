package com.futo.platformplayer.services

import android.media.AudioManager

/** Decides if playback resumes when audio focus comes back after a focus loss paused it. */
object AudioFocusResume {
    /** Values of Settings.playback.restartPlaybackAfterLoss (R.array.restart_playback_after_loss). */
    const val NEVER = 0
    const val WITHIN_10_SECONDS = 1
    const val WITHIN_30_SECONDS = 2
    const val ALWAYS = 3

    /** True for the audio modes the system sets while a phone or VoIP call rings, is screened, or is active. */
    fun isCallMode(mode: Int): Boolean = when (mode) {
        AudioManager.MODE_RINGTONE,
        AudioManager.MODE_IN_CALL,
        AudioManager.MODE_IN_COMMUNICATION,
        AudioManager.MODE_CALL_SCREENING -> true
        else -> false
    }

    /** A call rings and lasts much longer than the time limits, so a pause from a call resumes after any duration, unless the setting is Never. */
    fun shouldResume(setting: Int, lossDurationMs: Long, lossFromCall: Boolean): Boolean = when (setting) {
        NEVER -> false
        ALWAYS -> true
        WITHIN_10_SECONDS -> lossFromCall || lossDurationMs < 10_000
        WITHIN_30_SECONDS -> lossFromCall || lossDurationMs < 30_000
        else -> false
    }
}
