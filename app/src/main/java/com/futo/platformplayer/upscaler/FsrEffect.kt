package com.futo.platformplayer.upscaler

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram

@UnstableApi
internal class FsrEffect(private val run: UpscalerRun) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        FsrShaderProgram(context, useHdr, run)
}
