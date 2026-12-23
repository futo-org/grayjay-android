package com.futo.platformplayer.tv.views

import android.content.Context
import android.graphics.Color
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import androidx.core.widget.doAfterTextChanged
import com.futo.platformplayer.R
import com.futo.platformplayer.tv.search.TvSearchKeyboard
import com.futo.platformplayer.tv.views.TvUi.dp

internal class TvTextEditor(
    context: Context,
    title: String,
    description: String,
    initial: String,
    required: Boolean = false,
    regex: String? = null,
    regexWarning: String? = null,
    submit: (String) -> Unit
) : LinearLayout(context) {
    private val input = EditText(context).apply {
        id = R.id.field_input
        setTextColor(Color.WHITE)
        textSize = 20f
        contentDescription = title
        setSingleLine(true)
        showSoftInputOnFocus = false
        imeOptions = EditorInfo.IME_ACTION_DONE
        setBackgroundResource(R.drawable.tv_channel_input)
        setPadding(context.dp(16), context.dp(10), context.dp(16), context.dp(10))
        setText(initial)
        setSelection(text.length)
    }
    private val error = TvUi.text(context, "", 13f).apply {
        setTextColor(context.getColor(R.color.pastel_red))
        visibility = View.GONE
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val keyboard: TvSearchKeyboard

    init {
        orientation = HORIZONTAL
        val editor = TvUi.column(context)
        editor.addView(TvUi.heading(context, title).apply { textSize = 20f })
        if (description.isNotBlank()) editor.addView(TvUi.text(context, description, 14f, true).apply {
            setPadding(0, context.dp(12), 0, 0)
        })
        editor.addView(input, LayoutParams(-1, context.dp(56)).apply { topMargin = context.dp(20) })
        editor.addView(error, LayoutParams(-1, -2).apply { topMargin = context.dp(8) })
        val format = com.futo.platformplayer.api.media.platforms.js.SourcePluginConfig.Setting(title, type = "String", regex = regex)
        val formatWarning = regexWarning?.takeIf { it.isNotBlank() } ?: context.getString(R.string.plugin_incorrect_format)
        fun save() {
            val value = input.text.toString()
            if (required && value.isBlank()) {
                error.text = context.getString(R.string.plugin_field_required, title)
                error.visibility = View.VISIBLE
            } else if (!format.hasValidFormat(value)) {
                error.text = formatWarning
                error.visibility = View.VISIBLE
            } else submit(value)
        }
        fun insert(value: String) {
            val start = input.selectionStart.coerceAtLeast(0)
            val end = input.selectionEnd.coerceAtLeast(0)
            input.text.replace(minOf(start, end), maxOf(start, end), value)
            input.setSelection(minOf(start, end) + value.length)
        }
        keyboard = TvSearchKeyboard(context, ::insert, {
            val start = input.selectionStart.coerceAtLeast(0)
            val end = input.selectionEnd.coerceAtLeast(0)
            if (start != end) insert("")
            else if (start > 0) input.text.delete(Character.offsetByCodePoints(input.text, start, -1), start)
        }, ::save, { input.requestFocus() }, { input.requestFocus() }, allowUppercase = true) { event ->
            if (event.keyCode == KeyEvent.KEYCODE_ENTER || event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                if (event.action == KeyEvent.ACTION_UP) save()
                true
            } else input.dispatchKeyEvent(event)
        }
        keyboard.findViewById<android.widget.TextView>(R.id.tv_search_keyboard_submit).setText(R.string.save)
        addView(keyboard, LayoutParams(context.dp(292), -2).apply { marginEnd = context.dp(32) })
        addView(editor, LayoutParams(0, -2, 1f))
        input.setOnClickListener { keyboard.focusLast() }
        input.setOnEditorActionListener { _, _, _ -> save(); true }
        input.doAfterTextChanged {
            error.text = formatWarning
            error.visibility = if (!it.isNullOrEmpty() && !format.hasValidFormat(it.toString())) View.VISIBLE else View.GONE
        }
    }

    fun focusKeyboard() { keyboard.focusLast() }
}
