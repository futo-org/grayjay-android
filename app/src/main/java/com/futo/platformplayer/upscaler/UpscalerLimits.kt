package com.futo.platformplayer.upscaler

internal object UpscalerLimits {
    fun supports(width: Int, height: Int, scale: Int, maxTextureSize: Int): Boolean =
        width > 0 && height > 0 && scale in 1..4 &&
            width.toLong() * height <= 960L * 540 &&
            width.toLong() * scale <= maxTextureSize &&
            height.toLong() * scale <= maxTextureSize
}
