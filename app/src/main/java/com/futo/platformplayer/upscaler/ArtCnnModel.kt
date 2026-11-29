package com.futo.platformplayer.upscaler

internal enum class ArtCnnModel(val assetFolder: String, private val sha256: String) {
    C4F16_DS("c4f16_ds", "2679608469a77338346e2a963ad888789a4bb1b3ae250ae8de852e5f7b833ad7");

    val definition: UpscaleModel
        get() = UpscaleModel("upscaler/artcnn/$assetFolder-2x.tflite", 256, 2, 8, sha256)
}
