package com.futo.platformplayer.views.pills

import android.content.Context
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.futo.platformplayer.R
import com.futo.platformplayer.constructs.Event0
import com.futo.platformplayer.states.StateApp
import com.futo.platformplayer.views.mobile.inflateMobileLayout
import com.futo.platformplayer.views.mobile.usesMobileV2

class RoundButton : LinearLayout {
    val icon: ImageView;
    val text: TextView;

    val onClick = Event0();
    val handler: ((RoundButton)->Unit)?;

    val iconResource: Int;
    val tagRef: Any?;

    constructor(context : Context, iconRes: Int, title: String, tag: Any? = null, handler: ((RoundButton)->Unit)? = null) : super(context) {
        inflateMobileLayout(R.layout.button_round, R.layout.button_round_v2);
        this.tagRef = tag;
        this.handler = handler;
        this.iconResource = iconRes;

        icon = findViewById(R.id.pill_icon);
        text = findViewById(R.id.pill_text);

        icon.setImageResource(iconRes);
        if (context.usesMobileV2) icon.contentDescription = title
        text.text = title;

        icon.setOnClickListener {
            onClick.emit();
            if(handler != null)
                handler(this@RoundButton);
        };
    }

    constructor(context : Context, attrs : AttributeSet) : super(context, attrs) {
        inflateMobileLayout(R.layout.button_round, R.layout.button_round_v2);
        tagRef = null;
        handler = null;
        iconResource = -1;

        icon = findViewById(R.id.pill_icon);
        text = findViewById(R.id.pill_text);

        findViewById<LinearLayout>(R.id.root).setOnClickListener {
            onClick.emit();
        };
    }

    companion object {
        val WIDTH = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 55f, StateApp.instance.context.resources.displayMetrics);
    }
}