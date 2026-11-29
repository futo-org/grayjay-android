package com.futo.platformplayer.upscaler

import android.opengl.GLES31.*
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi

@UnstableApi
internal object GpuTexture {
    fun createRgba8(width: Int, height: Int): Int {
        val texture = GlUtil.generateTexture()
        try {
            GlUtil.bindTexture(GL_TEXTURE_2D, texture, GL_LINEAR)
            // GLES image load/store requires immutable, sized texture storage.
            glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGBA8, width, height)
            GlUtil.checkGlError()
            return texture
        } catch (error: Exception) {
            glDeleteTextures(1, intArrayOf(texture), 0)
            throw error
        }
    }
}
