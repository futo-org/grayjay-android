package com.futo.platformplayer.upscaler

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal data class FsrOutputSize(val width: Int, val height: Int) {
    companion object {
        fun forScreen(inputWidth: Int, inputHeight: Int, screenWidth: Int, screenHeight: Int, maxTextureSize: Int): FsrOutputSize? {
            if (inputWidth <= 0 || inputHeight <= 0 || screenWidth <= 0 || screenHeight <= 0 ||
                inputWidth.toLong() * inputHeight > 960L * 540 ||
                inputWidth > maxTextureSize || inputHeight > maxTextureSize) return null
            val longSide = min(max(screenWidth, screenHeight), maxTextureSize)
            val shortSide = min(min(screenWidth, screenHeight), maxTextureSize)
            val targetWidth = if (inputWidth >= inputHeight) longSide else shortSide
            val targetHeight = if (inputWidth >= inputHeight) shortSide else longSide
            val scale = min(targetWidth.toDouble() / inputWidth, targetHeight.toDouble() / inputHeight).coerceAtLeast(1.0)
            return FsrOutputSize((inputWidth * scale).roundToInt(), (inputHeight * scale).roundToInt())
        }
    }
}
