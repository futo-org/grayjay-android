package com.futo.platformplayer.upscaler

import android.content.Context
import android.opengl.GLES31.*
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi

@UnstableApi
internal class RestorationFsrPass(context: Context, useFsr: Boolean = true) : AutoCloseable {
    private val pack = ComputeProgram(context, "upscaler/shaders/restore_pack.comp")
    private val unpack = ComputeProgram(context, "upscaler/shaders/restore_unpack.comp")
    private val renderer = if (useFsr) FsrRenderer(context) else null
    private val screen = FsrScreenSize.read(context)
    private var width = 0
    private var height = 0
    private var tensorWidth = 0
    private var tensorHeight = 0

    fun configure(width: Int, height: Int, maximum: Int): Size {
        require(width >= 8 && height >= 8)
        this.width = width
        this.height = height
        tensorWidth = align(width)
        tensorHeight = align(height)
        val renderer = renderer ?: return Size(width, height)
        val output = checkNotNull(FsrOutputSize.forScreen(width, height, screen.width, screen.height, maximum))
        renderer.configure(width, height, output.width, output.height)
        return Size(output.width, output.height)
    }

    fun pack(texture: Int, buffer: Int) {
        pack.use()
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, texture)
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 0, buffer)
        pack.setInt("uFrame", 0)
        pack.setInts("uSourceSize", width, height)
        pack.setInts("uTensorSize", tensorWidth, tensorHeight)
        pack.dispatch(tensorWidth, tensorHeight)
    }

    fun unpack(buffer: Int, texture: Int) {
        unpack.use()
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 0, buffer)
        glBindImageTexture(0, texture, 0, false, 0, GL_WRITE_ONLY, GL_RGBA8)
        unpack.setInts("uFrameSize", width, height)
        unpack.setInt("uTensorWidth", tensorWidth)
        unpack.dispatch(width, height)
        GlUtil.checkGlError()
    }

    fun draw(texture: Int) = checkNotNull(renderer).draw(texture)

    override fun close() {
        renderer?.close()
        pack.close()
        unpack.close()
    }

    companion object {
        fun align(size: Int): Int = (size + 7) / 8 * 8
    }
}
