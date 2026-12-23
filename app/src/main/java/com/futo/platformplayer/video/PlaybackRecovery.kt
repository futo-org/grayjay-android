package com.futo.platformplayer.video

class PlaybackRecovery(private val now: () -> Long, private val limitMs: () -> Long) {
    private var _lossTime: Long? = null
    private var _lastRetryTime = 0L
    private var _retries = 0

    val remainingMs: Long?
        get() = _lossTime?.let { (limitMs() - (now() - it)).coerceAtLeast(0) }

    fun onError(isOnline: Boolean): Long? {
        if (limitMs() <= 0)
            return null

        val time = now()
        _lossTime = _lossTime ?: time
        if (time - _lastRetryTime > 30_000)
            _retries = 0
        if (!isOnline || _retries >= RETRY_DELAYS_MS.size)
            return null

        val delay = RETRY_DELAYS_MS[_retries++]
        _lastRetryTime = time + delay
        return delay
    }

    fun onConnectionAvailable(): Boolean {
        val shouldRestart = (remainingMs ?: 0) > 0
        if (_lossTime != null)
            reset()
        return shouldRestart
    }

    fun onReady() {
        _lossTime = null
    }

    fun reset() {
        _lossTime = null
        _retries = 0
    }

    companion object {
        private val RETRY_DELAYS_MS = longArrayOf(500, 2_000, 5_000)
    }
}
