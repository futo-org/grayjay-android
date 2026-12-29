package com.futo.platformplayer.views.mobile

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.CheckedTextView
import android.widget.ImageButton
import android.widget.ListView
import android.widget.SpinnerAdapter
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatSpinner
import androidx.appcompat.widget.ListPopupWindow
import androidx.core.content.res.use
import androidx.core.view.ViewCompat
import com.futo.platformplayer.R

class SortButtonV2(context: Context, attrs: AttributeSet) : AppCompatSpinner(context, attrs) {
    private enum class Field(
        @get:StringRes val title: Int,
        @get:DrawableRes val icon: Int,
        val descendingFirst: Boolean = true
    ) {
        NAME(R.string.name, R.drawable.ic_sort_name_v2, descendingFirst = false),
        VIEWS(R.string.v2_sort_views, R.drawable.ic_sort_views_v2),
        WATCH_TIME(R.string.v2_sort_watch_time, R.drawable.ic_schedule_400),
        MODIFIED(R.string.v2_sort_modified, R.drawable.ic_sort_edit_v2),
        CREATED(R.string.v2_sort_created, R.drawable.ic_sort_created_v2),
        PLAYED(R.string.v2_sort_played, R.drawable.ic_sort_played_v2),
        DOWNLOADED(R.string.v2_sort_downloaded, R.drawable.ic_feed_download_v2),
        RELEASED(R.string.v2_sort_released, R.drawable.ic_sort_released_v2),
        SIZE(R.string.v2_sort_size, R.drawable.ic_sort_size_v2),
        TYPE(R.string.v2_sort_type, R.drawable.ic_music, descendingFirst = false)
    }

    // The existing spinners store each field as two adjacent positions, ascending first.
    private val fields = context.obtainStyledAttributes(attrs, R.styleable.SortButtonV2).use {
        when (it.getResourceId(R.styleable.SortButtonV2_sortOptionsV2, 0)) {
            R.array.subscriptions_sortby_array -> listOf(Field.NAME, Field.VIEWS, Field.WATCH_TIME)
            R.array.playlists_sortby_array -> listOf(Field.NAME, Field.MODIFIED, Field.CREATED, Field.PLAYED)
            R.array.downloads_sortby_array -> listOf(Field.NAME, Field.DOWNLOADED, Field.RELEASED, Field.SIZE, Field.TYPE)
            else -> error("Missing sort options")
        }
    }
    private var popup: ListPopupWindow? = null
    private var displayedPosition = INVALID_POSITION
    private val direction by lazy(LazyThreadSafetyMode.NONE) {
        (parent as ViewGroup).findViewById<ImageButton>(R.id.sort_direction_v2).apply {
            setOnClickListener {
                if (selectedItemPosition >= 0) setSelection(selectedItemPosition xor 1)
            }
        }
    }

    override fun setAdapter(adapter: SpinnerAdapter?) {
        if (adapter == null) return super.setAdapter(null)
        super.setAdapter(object : SpinnerAdapter by adapter {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val image = convertView as? AppCompatImageView ?: AppCompatImageView(context).apply {
                    imageTintList = context.getColorStateList(R.color.v2_text)
                    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                image.setImageResource(icon(position))
                return image
            }
        })
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val position = selectedItemPosition
        if (position < 0 || position == displayedPosition) return
        displayedPosition = position
        val order = orderLabel(position)
        tooltipText = order
        ViewCompat.setStateDescription(this, order)
        direction.scaleY = if (position % 2 == 0) -1f else 1f
        direction.contentDescription = context.getString(R.string.v2_sort_switch, orderLabel(position xor 1))
        direction.tooltipText = direction.contentDescription
    }

    override fun performClick(): Boolean {
        if (selectedItemPosition < 0 || popup != null) return true
        val selected = selectedItemPosition / 2
        val menu = ListPopupWindow(context).apply {
            anchorView = this@SortButtonV2
            isModal = true
            setDropDownGravity(Gravity.END)
            setBackgroundDrawable(context.getDrawable(R.drawable.v2_sort_menu))
            val available = rootView.width - 2 * resources.getDimensionPixelSize(R.dimen.v2_gutter)
            val baseWidth = resources.getDimensionPixelSize(R.dimen.v2_sort_menu_width)
            width = minOf((baseWidth * resources.configuration.fontScale.coerceAtLeast(1f)).toInt(), available)
            setAdapter(FieldAdapter())
            setOnItemClickListener { _, _, index, _ ->
                if (index != selected) {
                    val position = index * 2 + if (fields[index].descendingFirst) 1 else 0
                    this@SortButtonV2.setSelection(position)
                }
                dismiss()
            }
            setOnDismissListener { popup = null }
        }
        popup = menu
        menu.show()
        menu.listView?.choiceMode = ListView.CHOICE_MODE_SINGLE
        menu.setSelection(selected)
        return true
    }

    override fun onDetachedFromWindow() {
        popup?.dismiss()
        super.onDetachedFromWindow()
    }

    @DrawableRes
    private fun icon(position: Int): Int {
        val field = fields[position / 2]
        return if (field == Field.TYPE && position % 2 == 1) R.drawable.ic_smart_display else field.icon
    }

    private fun orderLabel(position: Int): String {
        val field = fields[position / 2]
        val descending = position % 2 == 1
        val format = when (field) {
            Field.TYPE -> return context.getString(if (descending) R.string.v2_sort_video_first else R.string.v2_sort_audio_first)
            Field.SIZE -> if (descending) R.string.v2_sort_largest else R.string.v2_sort_smallest
            Field.NAME, Field.VIEWS, Field.WATCH_TIME -> if (descending) R.string.v2_sort_descending else R.string.v2_sort_ascending
            else -> if (descending) R.string.v2_sort_newest else R.string.v2_sort_oldest
        }
        return context.getString(format, context.getString(field.title))
    }

    private inner class FieldAdapter : ArrayAdapter<String>(
        this@SortButtonV2.context, R.layout.item_sort_v2, fields.map { resources.getString(it.title) }
    ) {
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = super.getView(position, convertView, parent) as CheckedTextView
            // The popup measures detached rows before they can inherit direction and reserve space for the start icon.
            row.layoutDirection = this@SortButtonV2.layoutDirection
            val index = if (position == selectedItemPosition / 2) selectedItemPosition else position * 2
            val size = resources.getDimensionPixelSize(R.dimen.v2_sort_icon_size)
            val image = context.getDrawable(icon(index))?.apply { setBounds(0, 0, size, size) }
            row.setCompoundDrawablesRelative(image, null, null, null)
            return row
        }
    }
}
