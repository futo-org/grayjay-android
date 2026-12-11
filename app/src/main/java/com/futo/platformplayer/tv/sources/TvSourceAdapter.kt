package com.futo.platformplayer.tv.sources

import android.content.res.ColorStateList
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.futo.platformplayer.R
import com.futo.platformplayer.tv.views.TvUi
import com.futo.platformplayer.tv.views.TvUi.dp
import com.futo.platformplayer.tv.views.TvUi.lines

internal class TvSourceAdapter(
    private val open: (TvSourceInfo) -> Unit,
    private val rail: () -> Unit,
    private val focused: (Int) -> Unit
) : RecyclerView.Adapter<TvSourceAdapter.Card>() {
    val sources = mutableListOf<TvSourceInfo>()

    override fun getItemCount() = sources.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Card(TvUi.column(parent.context)).also { holder ->
            val animation = holder.root.onFocusChangeListener
            holder.root.setOnFocusChangeListener { view, hasFocus ->
                animation?.onFocusChange(view, hasFocus)
                if (hasFocus && holder.bindingAdapterPosition != RecyclerView.NO_POSITION)
                    focused(holder.bindingAdapterPosition)
            }
            holder.root.setOnKeyListener { _, key, event ->
                if (key == KeyEvent.KEYCODE_DPAD_LEFT && holder.bindingAdapterPosition % 3 == 0) {
                    if (event.action == KeyEvent.ACTION_DOWN) rail()
                    true
                } else false
            }
        }

    override fun onBindViewHolder(holder: Card, position: Int) {
        val item = sources[position]
        holder.name.text = item.name
        holder.status.text = holder.root.context.getString(
            when {
                item.template -> R.string.create
                !item.installed -> R.string.tv_source_available
                item.enabled -> R.string.tv_enabled
                else -> R.string.tv_disabled
            })
        holder.platformTag.text = item.platformName
        holder.platformTag.isVisible = !item.platformName.isNullOrBlank()
        holder.status.setBackgroundResource(if (item.template) R.drawable.background_button_primary_round_4dp else 0)
        holder.status.backgroundTintList = if (item.template)
            ColorStateList.valueOf(holder.root.context.getColor(R.color.purple_500)) else null
        holder.status.setTextColor(holder.root.context.getColor(if (item.template) R.color.white else R.color.gray_ac))
        holder.status.setPadding(holder.root.context.dp(16), holder.root.context.dp(4), holder.root.context.dp(16), holder.root.context.dp(4))
        item.icon?.setImageView(holder.icon, R.drawable.ic_sources)
            ?: holder.icon.setImageResource(R.drawable.ic_sources)
        holder.root.contentDescription = "${item.name}, ${holder.status.text}"
        holder.root.setOnClickListener { open(item) }
    }

    override fun onViewRecycled(holder: Card) {
        holder.requests.clear(holder.icon)
    }

    class Card(val root: LinearLayout) : RecyclerView.ViewHolder(root) {
        val icon = ImageView(root.context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        val requests = Glide.with(icon)
        val name = TvUi.text(root.context, "", 20f).apply {
            lines(1)
            gravity = Gravity.CENTER
        }
        val platformTag = TvUi.text(root.context, "", 12f, true).apply {
            lines(1)
            setBackgroundResource(R.drawable.background_2e_round_4dp)
            setPadding(context.dp(8), context.dp(2), context.dp(8), context.dp(2))
        }
        val status = TvUi.text(root.context, "", 13f, true).apply {
            lines(1)
            gravity = Gravity.CENTER
        }

        init {
            val c = root.context
            root.gravity = Gravity.CENTER_HORIZONTAL
            root.setPadding(c.dp(18), c.dp(24), c.dp(18), c.dp(20))
            root.addView(icon, LinearLayout.LayoutParams(c.dp(64), c.dp(64)))
            root.addView(name, LinearLayout.LayoutParams(-1, -2).apply { topMargin = c.dp(16) })
            root.addView(platformTag, LinearLayout.LayoutParams(-2, -2).apply { topMargin = c.dp(6) })
            root.addView(status, LinearLayout.LayoutParams(-2, -2).apply { topMargin = c.dp(6) })
            root.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            TvUi.focusable(root)
            root.setBackgroundResource(R.drawable.tv_panel_item)
            root.layoutParams = RecyclerView.LayoutParams(-1, -2).apply { setMargins(c.dp(6), c.dp(6), c.dp(10), c.dp(12)) }
        }
    }
}
