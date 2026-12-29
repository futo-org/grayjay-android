package com.futo.platformplayer.views.buttons

import android.content.Context
import android.widget.LinearLayout
import android.widget.TextView
import com.futo.platformplayer.R
import com.futo.platformplayer.views.mobile.inflateMobileLayout
import com.futo.platformplayer.views.mobile.usesMobileV2

class StandardButton : LinearLayout {
    private val _root: LinearLayout;
    private val _text: TextView;

    constructor(context: Context, text: String, onClick: ()->Unit) : super(context) {
        inflateMobileLayout(R.layout.view_button_standard, R.layout.view_button_standard_v2);
        _root = findViewById(R.id.root);
        _text = findViewById(R.id.text_button);
        _text.text = text;
        _root.setOnClickListener {
            onClick.invoke();
        }
    }

    fun withPrimaryBackground() = withBackground(R.drawable.background_button_primary)

    fun withAccentBackground() = withBackground(R.drawable.background_button_accent)

    fun withBackground(id: Int): StandardButton {
        if (context.usesMobileV2) {
            val primary = id == R.drawable.background_button_primary
            val color = if (primary) R.color.v2_on_accent else R.color.v2_text
            _text.setTextColor(context.getColor(color))
            _root.setBackgroundResource(when (id) {
                R.drawable.background_button_primary -> R.drawable.v2_accent
                R.drawable.background_button_accent -> R.drawable.v2_button
                else -> id
            })
        } else {
            _root.setBackgroundResource(id)
        }
        return this
    }
}