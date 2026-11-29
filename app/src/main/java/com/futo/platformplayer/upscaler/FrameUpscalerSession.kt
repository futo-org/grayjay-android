package com.futo.platformplayer.upscaler

internal interface FrameUpscalerSession : AutoCloseable {
    val inputBuffer: Int
    val outputBuffer: Int
    fun run()
}
