package com.futo.platformplayer.upscaler

internal object RestorationModel {
    val DEH264_LIGHT = UpscaleModel(
        "upscaler/deh264/rtmosr-light.tflite", 128, 1, 0,
        "efd74ddf26239981fea2a3bb3c8fc788dd7896ace80f00d5ef0162c4da52de54",
        isRestoration = true
    )
    val DEH264_ONLY = DEH264_LIGHT.copy(useFsr = false)
}
