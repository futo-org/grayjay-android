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
internal class AdaptiveUpscaleShaderProgram(
    private val context: Context,
    private val useHdr: Boolean,
    private val model: UpscaleModel,
    private val run: UpscalerRun,
    private val factory: ((Int, Int) -> FrameUpscalerSession)? = null
) : BaseGlShaderProgram(useHdr, 1) {
    private val copy = GlProgram(context, "upscaler/shaders/copy.vert", "upscaler/shaders/copy.frag").apply {
        setBufferAttribute("aPosition", GlUtil.getNormalizedCoordinateBounds(), 4)
    }
    private val pack = ComputeProgram(context, "upscaler/shaders/frame_pack.comp")
    private val unpack = ComputeProgram(context, "upscaler/shaders/frame_unpack.comp")
    private var session: FrameUpscalerSession? = null
    private var restoration: RestorationFsrPass? = null
    private var tensorWidth = 0
    private var tensorHeight = 0
    private var budget = FrameBudget()
    private var width = 0
    private var height = 0
    private var outputTexture = 0
    private var failed = false
    private val framebuffer = IntArray(1)
    private val viewport = IntArray(4)

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        session?.close()
        session = null
        if (outputTexture != 0) GlUtil.deleteTexture(outputTexture)
        outputTexture = 0
        width = inputWidth
        height = inputHeight
        tensorWidth = if (model.isRestoration) RestorationFsrPass.align(width) else width
        tensorHeight = if (model.isRestoration) RestorationFsrPass.align(height) else height
        run.resetPerformanceStatus()
        budget = FrameBudget()
        if (failed || !run.enabled) return Size(width, height)
        if (useHdr) {
            fail(R.string.upscaler_sdr_only)
            return Size(width, height)
        }
        val maximum = IntArray(1)
        glGetIntegerv(GL_MAX_TEXTURE_SIZE, maximum, 0)
        if (!UpscalerLimits.supports(width, height, model.scale, maximum[0])) {
            fail(R.string.upscaler_resolution_limit)
            return Size(width, height)
        }
        try {
            val renderer = glGetString(GL_RENDERER).orEmpty().lowercase()
            check(listOf("swiftshader", "llvmpipe", "software", "emulator").none { renderer.contains(it) }) {
                "Software graphics cannot provide accelerated upscaling"
            }
            outputTexture = GpuTexture.createRgba8(width * model.scale, height * model.scale)
            val output = if (model.isRestoration) {
                if (restoration == null) restoration = RestorationFsrPass(context, model.useFsr)
                checkNotNull(restoration).configure(width, height, maximum[0])
            } else Size(width * model.scale, height * model.scale)
            if (startSession()) return output
        } catch (error: Exception) {
            fail(R.string.upscaler_gpu_unavailable, error)
        }
        return Size(width, height)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        glGetIntegerv(GL_FRAMEBUFFER_BINDING, framebuffer, 0)
        glGetIntegerv(GL_VIEWPORT, viewport, 0)
        if (failed || !run.enabled || session == null) {
            drawCopy(inputTexId)
            return
        }
        val started = System.nanoTime()
        try {
            val engine = checkNotNull(session)
            val restore = restoration
            if (restore != null) {
                restore.pack(inputTexId, engine.inputBuffer)
                engine.run()
                restore.unpack(engine.outputBuffer, outputTexture)
                restoreFramebuffer()
                if (model.useFsr) restore.draw(outputTexture) else drawCopy(outputTexture)
            } else {
                pack.use()
                glActiveTexture(GL_TEXTURE0)
                glBindTexture(GL_TEXTURE_2D, inputTexId)
                glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 0, engine.inputBuffer)
                pack.setInt("uFrame", 0)
                pack.setInts("uFrameSize", width, height)
                pack.dispatch(width, height)
                engine.run()
                unpack.use()
                glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 0, engine.outputBuffer)
                glBindImageTexture(0, outputTexture, 0, false, 0, GL_WRITE_ONLY, GL_RGBA8)
                unpack.setInts("uFrameSize", width * model.scale, height * model.scale)
                unpack.dispatch(width * model.scale, height * model.scale)
                drawCopy(outputTexture)
            }
            glFinish()
            GlUtil.checkGlError()
            val elapsed = System.nanoTime() - started
            if (budget.shouldDisable(elapsed, run.frameBudgetNs)) {
                fail(R.string.upscaler_too_slow, IllegalStateException(
                    "GPU ${width}x$height took ${elapsed / 1_000_000} ms (budget ${run.frameBudgetNs / 1_000_000} ms)"))
                drawCopy(inputTexId)
            } else {
                run.reportFrame(budget.isLagging)
            }
        } catch (error: Exception) {
            fail(R.string.upscaler_gpu_unavailable, error)
            drawCopy(inputTexId)
        }
    }

    override fun release() {
        try {
            session?.close()
            session = null
            if (outputTexture != 0) GlUtil.deleteTexture(outputTexture)
            outputTexture = 0
            restoration?.close()
            restoration = null
            pack.close()
            unpack.close()
            copy.delete()
        } finally {
            super.release()
        }
    }

    private fun startSession(): Boolean {
        if (!run.enabled) return false
        run.resetPerformanceStatus()
        run.onStarting()
        try {
            session = factory?.invoke(tensorWidth, tensorHeight)
                ?: LiteRtGpuSession(context, model, tensorWidth, tensorHeight)
            Logger.i("AdaptiveUpscaler", "Started GPU ${width}x$height")
            if (!run.enabled) {
                session?.close()
                session = null
                return false
            }
            return true
        } catch (error: Exception) {
            fail(R.string.upscaler_gpu_unavailable, error)
        } catch (error: LinkageError) {
            fail(R.string.upscaler_gpu_unavailable, error)
        }
        return false
    }

    private fun restoreFramebuffer() {
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer[0])
        glViewport(viewport[0], viewport[1], viewport[2], viewport[3])
    }

    private fun drawCopy(texture: Int) {
        restoreFramebuffer()
        copy.use()
        copy.setSamplerTexIdUniform("uFrame", texture, 0)
        copy.bindAttributesAndUniforms()
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun fail(reason: Int, error: Throwable? = null) {
        if (failed) return
        failed = true
        session?.close()
        session = null
        if (run.enabled) run.onFailure(reason, error)
    }
}
