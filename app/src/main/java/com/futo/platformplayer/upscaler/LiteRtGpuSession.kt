package com.futo.platformplayer.upscaler

import android.content.Context
import androidx.annotation.Keep

@Keep
internal class LiteRtGpuSession(context: Context, model: UpscaleModel, width: Int = model.tileSize, height: Int = model.tileSize) : FrameUpscalerSession {
    private var handle = 0L

    override val inputBuffer: Int
    override val outputBuffer: Int

    init {
        System.loadLibrary("grayjay_upscaler")
        val bytes = FrameModel.load(context, model, width, height)
        handle = nativeCreate(bytes, context.applicationInfo.nativeLibraryDir, width, height, model.scale)
        try {
            val buffers = nativeBuffers(handle)
            inputBuffer = buffers[0]
            outputBuffer = buffers[1]
        } catch (error: Throwable) {
            close()
            throw error
        }
    }

    override fun run() {
        check(handle != 0L)
        nativeRun(handle)
    }

    override fun close() {
        if (handle != 0L) {
            nativeRelease(handle)
            handle = 0L
        }
    }

    private external fun nativeCreate(model: ByteArray, libraryDir: String, width: Int, height: Int, scale: Int): Long
    private external fun nativeBuffers(handle: Long): IntArray
    private external fun nativeRun(handle: Long)
    private external fun nativeRelease(handle: Long)
}
