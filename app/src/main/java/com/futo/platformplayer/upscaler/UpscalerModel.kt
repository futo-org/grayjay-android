package com.futo.platformplayer.upscaler

import androidx.annotation.StringRes
import com.futo.platformplayer.R

enum class UpscalerModel(
    val id: String,
    @StringRes val nameResource: Int,
    @StringRes val descriptionResource: Int
) {
    QUICK_SR_SMALL_2X("quicksr-small-2x", R.string.upscaler_model_small_2x, R.string.upscaler_model_small_2x_description),
    FSR_1("fsr-1", R.string.upscaler_model_fsr, R.string.upscaler_model_fsr_description),
    DEH264("deh264", R.string.upscaler_deh264_only, R.string.upscaler_deh264_only_description),
    DEH264_FSR("deh264-fsr", R.string.upscaler_deh264, R.string.upscaler_deh264_description),
    ART_CNN_C4F16_DS("artcnn-c4f16_ds", R.string.upscaler_artcnn_c4f16_ds, R.string.upscaler_artcnn_c4f16_ds_description);

    internal val definition: UpscaleModel?
        get() = when (this) {
            QUICK_SR_SMALL_2X -> UpscaleModel.QUICK_SR_SMALL_2X
            DEH264 -> RestorationModel.DEH264_ONLY
            DEH264_FSR -> RestorationModel.DEH264_LIGHT
            else -> artCnnDefinition?.definition
        }

    internal val artCnnDefinition: ArtCnnModel?
        get() = when (this) {
            ART_CNN_C4F16_DS -> ArtCnnModel.C4F16_DS
            else -> null
        }

    companion object {
        fun fromId(id: String?): UpscalerModel =
            entries.firstOrNull { it.id == id } ?: DEH264_FSR
    }
}
