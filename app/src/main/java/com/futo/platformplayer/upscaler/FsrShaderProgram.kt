package com.futo.platformplayer.upscaler

import android.content.Context
import android.opengl.GLES31.*
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import com.futo.platformplayer.R
import com.futo.platformplayer.logging.Logger

@UnstableApi
internal class FsrShaderProgram(
    private val context: Context,
    private val useHdr: Boolean,
    private val run: UpscalerRun
) : BaseGlShaderProgram(useHdr, 1) {
    private val copy = GlProgram(context, "upscaler/shaders/copy.vert", "upscaler/shaders/copy.frag").apply {
        setBufferAttribute("aPosition", GlUtil.getNormalizedCoordinateBounds(), 4)
    }
    private var renderer: FsrRenderer? = null
    private var failed = false
    private var budget = FrameBudget()

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        val original = Size(inputWidth, inputHeight)
        budget = FrameBudget()
        run.resetPerformanceStatus()
        if (failed || !run.enabled) return original
        if (useHdr) {
            fail(R.string.upscaler_sdr_only)
            return original
        }
        val maximum = IntArray(1)
        glGetIntegerv(GL_MAX_TEXTURE_SIZE, maximum, 0)
        val screen = FsrScreenSize.read(context)
        val output = FsrOutputSize.forScreen(inputWidth, inputHeight, screen.width, screen.height, maximum[0])
        if (output == null) {
            fail(R.string.upscaler_resolution_limit)
            return original
        }
        try {
            val gpu = glGetString(GL_RENDERER).orEmpty()
            check(listOf("swiftshader", "llvmpipe", "software", "emulator").none { gpu.contains(it, true) }) {
                "Software graphics cannot provide GPU upscaling"
            }
            if (renderer == null) renderer = FsrRenderer(context)
            checkNotNull(renderer).configure(inputWidth, inputHeight, output.width, output.height)
            Logger.i("FsrShaderProgram", "FSR 1.0 EASU + RCAS on $gpu: ${inputWidth}x$inputHeight to ${output.width}x${output.height}")
            return Size(output.width, output.height)
        } catch (error: Exception) {
            fail(R.string.upscaler_gpu_unavailable, error)
            return original
        }
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        if (failed || !run.enabled) {
            drawCopy(inputTexId)
            return
        }
        val started = System.nanoTime()
        try {
            checkNotNull(renderer).draw(inputTexId)
            glFinish()
            val elapsed = System.nanoTime() - started
            if (budget.shouldDisable(elapsed, run.frameBudgetNs)) {
                fail(R.string.upscaler_too_slow, IllegalStateException("FSR exceeded frame budget: ${elapsed / 1_000_000} ms"))
                drawCopy(inputTexId)
                return
            }
            run.reportFrame(budget.isLagging)
        } catch (error: Exception) {
            fail(R.string.upscaler_gpu_unavailable, error)
            drawCopy(inputTexId)
        }
    }

    override fun release() {
        try {
            renderer?.close()
            renderer = null
            copy.delete()
        } finally {
            super.release()
        }
    }

    private fun drawCopy(input: Int) {
        copy.use()
        copy.setSamplerTexIdUniform("uFrame", input, 0)
        copy.bindAttributesAndUniforms()
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
        GlUtil.checkGlError()
    }

    private fun fail(reason: Int, error: Throwable? = null) {
        if (failed) return
        failed = true
        run.onFailure(reason, error)
    }
}
