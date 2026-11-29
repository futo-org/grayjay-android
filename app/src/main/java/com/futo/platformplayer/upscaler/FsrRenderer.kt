package com.futo.platformplayer.upscaler

import android.content.Context
import android.opengl.GLES31.*
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi

@UnstableApi
internal class FsrRenderer(context: Context) : AutoCloseable {
    private var easu: GlProgram? = null
    private var rcas: GlProgram? = null
    private var texture = 0
    private var fbo = 0
    private var width = 0
    private var height = 0
    private val framebuffer = IntArray(1)
    private val viewport = IntArray(4)

    init {
        try {
            easu = createProgram(context, "EASU", "easu.frag")
            rcas = createProgram(context, "RCAS", "rcas.frag")
        } catch (error: Exception) {
            close()
            throw error
        }
    }

    fun configure(inputWidth: Int, inputHeight: Int, outputWidth: Int, outputHeight: Int) {
        require(inputWidth > 0 && inputHeight > 0 && outputWidth >= inputWidth && outputHeight >= inputHeight)
        releaseTexture()
        width = outputWidth
        height = outputHeight
        texture = GpuTexture.createRgba8(width, height)
        fbo = GlUtil.createFboForTexture(texture)
        checkNotNull(easu).setFloatsUniform("uInputSize", floatArrayOf(inputWidth.toFloat(), inputHeight.toFloat()))
        checkNotNull(easu).setFloatsUniform("uOutputSize", floatArrayOf(width.toFloat(), height.toFloat()))
        checkNotNull(rcas).setFloatsUniform("uInputSize", floatArrayOf(width.toFloat(), height.toFloat()))
    }

    fun draw(inputTexId: Int) {
        glGetIntegerv(GL_FRAMEBUFFER_BINDING, framebuffer, 0)
        glGetIntegerv(GL_VIEWPORT, viewport, 0)
        try {
            GlUtil.focusFramebufferUsingCurrentContext(fbo, width, height)
            drawPass(checkNotNull(easu), inputTexId)
            restoreFramebuffer()
            drawPass(checkNotNull(rcas), texture)
        } finally {
            restoreFramebuffer()
        }
    }

    override fun close() {
        releaseTexture()
        easu?.delete()
        easu = null
        rcas?.delete()
        rcas = null
    }

    private fun createProgram(context: Context, stage: String, wrapper: String): GlProgram {
        fun read(name: String) = context.assets.open("upscaler/fsr/$name").bufferedReader().use { it.readText() }
        val fragment = "#version 310 es\nprecision highp float;\nprecision highp int;\n" +
            "#define A_GPU 1\n#define A_GLSL 1\n#define FSR_${stage}_F 1\n" +
            read("ffx_a.h") + "\n" + read("ffx_fsr1.h") + "\n" + read(wrapper)
        return GlProgram(read("fullscreen.vert"), fragment).apply {
            setBufferAttribute("aPosition", GlUtil.getNormalizedCoordinateBounds(), 4)
        }
    }

    private fun drawPass(program: GlProgram, input: Int) {
        program.use()
        program.setSamplerTexIdUniform("uFrame", input, 0)
        program.bindAttributesAndUniforms()
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
        GlUtil.checkGlError()
    }

    private fun restoreFramebuffer() {
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer[0])
        glViewport(viewport[0], viewport[1], viewport[2], viewport[3])
    }

    private fun releaseTexture() {
        if (fbo != 0) glDeleteFramebuffers(1, intArrayOf(fbo), 0)
        if (texture != 0) GlUtil.deleteTexture(texture)
        fbo = 0
        texture = 0
    }
}
