package com.futo.platformplayer.upscaler

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Animatable
import android.util.AttributeSet
import android.view.accessibility.AccessibilityNodeInfo
import androidx.appcompat.widget.AppCompatImageButton
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.media3.common.util.UnstableApi
import com.futo.platformplayer.R

@UnstableApi
class UpscalerToggleButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatImageButton(context, attrs) {
    private var upscaler: PlayerUpscaler? = null
    private var loading = false

    init {
        setOnClickListener {
            upscaler?.let { it.setEnabled(!it.isEnabled) }
        }
        refresh()
    }

    fun bind(upscaler: PlayerUpscaler) {
        this.upscaler?.onChanged?.remove(this)
        this.upscaler = upscaler
        if (isAttachedToWindow) subscribe()
        refresh()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        subscribe()
        refresh()
    }

    override fun onDetachedFromWindow() {
        upscaler?.onChanged?.remove(this)
        (drawable as? Animatable)?.stop()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        updateAnimation(isVisible)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isCheckable = true
        info.isChecked = upscaler?.isEnabled == true
    }

    private fun subscribe() {
        upscaler?.onChanged?.remove(this)
        upscaler?.onChanged?.subscribe(this) { refresh() }
    }

    private fun refresh() {
        val enabled = upscaler?.isEnabled == true
        val status = upscaler?.statusResource ?: R.string.upscaler_off
        val starting = enabled && status == R.string.upscaler_starting
        val lagging = enabled && status == R.string.upscaler_lagging
        val animate = starting || lagging
        if (loading != animate) {
            (drawable as? Animatable)?.stop()
            loading = animate
            setImageResource(if (animate) R.drawable.ic_upscale_starting else R.drawable.ic_upscale)
        }
        isSelected = lagging || (enabled && status == R.string.upscaler_active)
        imageTintList = ColorStateList.valueOf(ContextCompat.getColor(context,
            if (lagging) R.color.pastel_red
            else if (isSelected) com.futo.futopay.R.color.primary else R.color.white))
        contentDescription = context.getString(
            if (starting) R.string.upscaler_cancel_starting
            else if (lagging) R.string.upscaler_disable_lagging
            else if (enabled) R.string.upscaler_disable else R.string.upscaler_enable)
        tooltipText = contentDescription
        ViewCompat.setStateDescription(this, context.getString(status))
        updateAnimation(isShown && isAttachedToWindow)
    }

    private fun updateAnimation(visible: Boolean) {
        (drawable as? Animatable)?.let {
            if (loading && visible) {
                if (!it.isRunning) it.start()
            } else it.stop()
        }
    }
}
