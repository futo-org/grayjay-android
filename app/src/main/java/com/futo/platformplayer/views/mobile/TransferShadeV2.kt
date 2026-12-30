package com.futo.platformplayer.views.mobile

import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import androidx.core.graphics.ColorUtils
import com.futo.platformplayer.R
import com.futo.platformplayer.dp
import com.google.android.material.color.MaterialColors
import kotlin.math.abs
import kotlin.math.roundToInt

internal class TransferShadeV2(private val image: View) {
    private val surface = MaterialColors.getColor(image, R.attr.v2TransferSurface)
    private val shadow = MaterialColors.getColor(image, R.attr.v2TransferShade)
    private val side = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, ramp(surface) { 1f - .96f * smooth(it / .88f) })
    private val vertical = GradientDrawable()
    private var previousHeight = 0
    private var previousMeter = -1
    private var previousText = 0

    init {
        image.foreground = LayerDrawable(arrayOf(vertical, side))
    }

    fun update(meter: Int = -1, textBottom: Int = 0) {
        val direction = if (image.layoutDirection == View.LAYOUT_DIRECTION_RTL)
            GradientDrawable.Orientation.RIGHT_LEFT else GradientDrawable.Orientation.LEFT_RIGHT
        if (side.orientation != direction) side.orientation = direction
        val height = image.height
        if (height <= 0 || (height == previousHeight && meter == previousMeter && textBottom == previousText)) return
        previousHeight = height
        previousMeter = meter
        previousText = textBottom
        val start = (textBottom.toFloat() / height - .085f).coerceIn(.18f, .5f)
        val radius = 21.dp(image.resources).toFloat()

        // Protect the text and darken the actual progress line, even when the title has wrapped.
        vertical.colors = ramp(shadow) { y ->
            if (meter < 0) {
                .83f - .72f * smooth((y - start) / (.905f - start)) + .12f * smooth((y - .43f) / .51f)
            } else {
                val visible = .17f + .49f * smooth((y - .22f) / .38f) - .50f * smooth((y - .45f) / .45f)
                val dim = .63f * (1f - smooth(abs(y * height - meter) / radius))
                1f - visible * (1f - dim)
            }
        }
    }

    private fun ramp(color: Int, opacity: (Float) -> Float) = IntArray(33) { i ->
        ColorUtils.setAlphaComponent(color, (opacity(i / 32f) * 255).roundToInt().coerceIn(0, 255))
    }

    private fun smooth(position: Float): Float {
        val t = position.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
