package com.futo.platformplayer.views.overlays.slideup

import android.content.Context
import android.util.AttributeSet
import android.widget.LinearLayout
import android.widget.TextView
import com.futo.platformplayer.R
import com.futo.platformplayer.views.mobile.inflateMobileLayout

class SlideUpMenuTitle : LinearLayout {
    private val _title: TextView;

    constructor(context: Context, attrs: AttributeSet? = null): super(context, attrs) {
        inflateMobileLayout(R.layout.overlay_slide_up_menu_title, R.layout.overlay_slide_up_menu_title_v2);

        _title = findViewById(R.id.slide_up_menu_group_title);
    }

    fun setTitle(title: String) {
        _title.text = title;
    }
}