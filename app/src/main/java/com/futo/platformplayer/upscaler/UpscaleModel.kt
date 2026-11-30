package com.futo.platformplayer.upscaler

internal data class UpscaleModel(
    val asset: String,
    val tileSize: Int,
    val scale: Int,
    val border: Int,
    val sha256: String,
    val isRestoration: Boolean = false,
    val useFsr: Boolean = true
) {
    init {
        require(tileSize > 2 * border && border >= 0)
        require(scale in 2..4 || (scale == 1 && isRestoration))
    }

    companion object {
        val QUICK_SR_SMALL_2X = UpscaleModel(
            "upscaler/quicksrnet-small-2x.tflite", 128, 2, 8,
            "603699c75fe25beef671070e24e90df3fe0f45c3cfe0104909cbb01decfccf02"
        )
    }
}
