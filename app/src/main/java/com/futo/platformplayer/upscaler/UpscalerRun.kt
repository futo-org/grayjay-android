package com.futo.platformplayer.upscaler

internal class UpscalerRun(
    val onActive: () -> Unit,
    val onFailure: (Int, Throwable?) -> Unit,
    val onStarting: () -> Unit = {},
    val onLagging: () -> Unit = {}
) {
    private var reportedLagging: Boolean? = null

    @Volatile var enabled = true
    @Volatile var frameBudgetNs = FrameBudget.forPlayback(30f, 1f)

    fun resetPerformanceStatus() {
        reportedLagging = null
    }

    fun reportFrame(lagging: Boolean) {
        if (!enabled || reportedLagging == lagging) return
        reportedLagging = lagging
        if (lagging) onLagging() else onActive()
    }
}
