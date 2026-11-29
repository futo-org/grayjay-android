package com.futo.platformplayer.upscaler

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.common.util.UnstableApi
import com.futo.platformplayer.R
import com.futo.platformplayer.views.overlays.slideup.SlideUpMenuGroup
import com.futo.platformplayer.views.overlays.slideup.SlideUpMenuItem

@UnstableApi
class UpscalerMenu(context: Context, private val upscaler: PlayerUpscaler) : LinearLayout(context) {
    private val items = UpscalerModel.entries.associateWith { model ->
        SlideUpMenuItem(context, R.drawable.ic_upscale, context.getString(model.nameResource),
            description = context.getString(model.descriptionResource), tag = model,
            call = { upscaler.selectModel(model) }, invokeParent = false).apply {
            findViewById<TextView>(R.id.slide_up_menu_item_subtext).apply {
                maxWidth = (64 * resources.displayMetrics.density).toInt()
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
            }
        }
    }
    private val group = SlideUpMenuGroup(context, context.getString(R.string.upscaler_model_title),
        context.getString(R.string.upscaler_select_hint), "upscaler", items.values.toList())

    init {
        orientation = VERTICAL
        addView(group)
        refresh()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        upscaler.onChanged.subscribe(this) { refresh() }
        refresh()
    }

    override fun onDetachedFromWindow() {
        upscaler.onChanged.remove(this)
        super.onDetachedFromWindow()
    }

    private fun refresh() {
        group.selectItem(upscaler.selectedModel)
        for ((model, item) in items) {
            val selected = model == upscaler.selectedModel
            val status = upscaler.statusResource
            val label = when (status) {
                R.string.upscaler_lagging -> R.string.upscaler_badge_lagging
                R.string.upscaler_starting, R.string.upscaler_active -> status
                else -> R.string.upscaler_off
            }
            item.setSubText(if (selected) context.getString(label) else "")
            item.findViewById<TextView>(R.id.slide_up_menu_item_subtext).apply {
                contentDescription = if (selected) context.getString(status) else null
                tooltipText = contentDescription
                setTextColor(context.getColor(if (selected && status == R.string.upscaler_lagging)
                    R.color.pastel_red else R.color.text_color_tinted))
            }
        }
    }
}
