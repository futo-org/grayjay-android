package com.futo.platformplayer.upscaler

internal class FrameBudget {
    private var warmupFrames = 0
    private var averageNs = 0.0
    private var slowDurationNs = 0L
    private var laggingFrames = 0
    private var recoveredFrames = 0
    private var previousBudgetNs = 0L

    var isLagging = false
        private set

    val frameLimitNs: Long
        get() = if (warmupFrames < WARMUP_FRAMES) WARMUP_MAX_FRAME_NS else MAX_FRAME_NS

    fun shouldDisable(elapsedNs: Long, budgetNs: Long): Boolean {
        if (elapsedNs > frameLimitNs) return true
        if (warmupFrames < WARMUP_FRAMES) {
            warmupFrames++
            return false
        }
        if (previousBudgetNs != budgetNs) {
            averageNs = 0.0
            slowDurationNs = 0
            laggingFrames = 0
            recoveredFrames = 0
            previousBudgetNs = budgetNs
        }
        averageNs = if (averageNs == 0.0) elapsedNs.toDouble()
            else averageNs * 0.8 + elapsedNs * 0.2
        if (averageNs > budgetNs) {
            recoveredFrames = 0
            laggingFrames++
            if (laggingFrames >= 3) isLagging = true
        } else {
            laggingFrames = 0
            recoveredFrames++
            if (recoveredFrames >= 15) isLagging = false
        }
        val toleratedNs = maxOf(budgetNs, MINIMUM_RATE_FRAME_NS)
        slowDurationNs = if (averageNs > toleratedNs) slowDurationNs + elapsedNs else 0
        return slowDurationNs >= SLOW_GRACE_NS
    }

    companion object {
        const val MAX_FRAME_NS = 250_000_000L
        const val WARMUP_FRAMES = 5
        const val WARMUP_MAX_FRAME_NS = 2_000_000_000L
        const val MINIMUM_RATE_FRAME_NS = 40_000_000L
        const val SLOW_GRACE_NS = 2_000_000_000L

        fun forPlayback(frameRate: Float, speed: Float): Long {
            val fps = if (frameRate.isFinite() && frameRate > 0) frameRate else 30f
            val rate = if (speed.isFinite() && speed > 0) speed else 1f
            return (1_000_000_000.0 / (fps * rate)).toLong().coerceAtLeast(1)
        }
    }
}
