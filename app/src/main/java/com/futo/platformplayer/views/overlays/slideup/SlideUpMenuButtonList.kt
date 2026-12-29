package com.futo.platformplayer.views.overlays.slideup

import android.content.Context
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.futo.platformplayer.R
import com.futo.platformplayer.constructs.Event1
import com.futo.platformplayer.dp
import com.futo.platformplayer.views.mobile.PlaybackRateBarV2
import com.futo.platformplayer.views.mobile.mobileLayout
import com.futo.platformplayer.views.mobile.usesMobileV2

class SlideUpMenuButtonList : LinearLayout {
    private val _root: ViewGroup
    private val useV2: Boolean

    val onClick = Event1<String>();
    val buttons: HashMap<String, LinearLayout> = hashMapOf();
    var _activeText: String? = null;
    val id: String?

    val scrollable: Boolean;

    constructor(context: Context, attrs: AttributeSet? = null, id: String? = null, scrollable: Boolean = false): super(context, attrs) {
        this.id = id
        this.scrollable = scrollable ?: false;

        useV2 = context.usesMobileV2
        val layout = if (useV2 && id == "playback_rate") {
            R.layout.overlay_playback_rate_v2
        } else if (scrollable) {
            context.mobileLayout(
                R.layout.overlay_slide_up_menu_button_list_scrollable,
                R.layout.overlay_slide_up_menu_button_list_scrollable_v2
            )
        } else {
            context.mobileLayout(
                R.layout.overlay_slide_up_menu_button_list,
                R.layout.overlay_slide_up_menu_button_list_v2
            )
        }
        LayoutInflater.from(context).inflate(layout, this, true)
        _root = findViewById(R.id.root);
    }

    fun setButtons(texts: List<String>, activeText: String? = null) {
        val rates = _root as? PlaybackRateBarV2
        if (rates != null) rates.clearChoices() else _root.removeAllViews()

        buttons.clear();
        for (t in texts) {
            val button = if (useV2) {
                val inflater = LayoutInflater.from(context)
                val layout = if (rates != null) R.layout.view_playback_rate_v2 else R.layout.view_sheet_choice_v2
                val view = inflater.inflate(layout, _root, false) as LinearLayout
                view.findViewById<TextView>(R.id.sheet_choice_label).text = t
                view.isSelected = t == activeText
                view
            } else {
                createClassicButton(t, t == activeText)
            }
            button.setOnClickListener {
                onClick.emit(t);
            };

            _activeText = activeText;
            buttons[t] = button;
            if (rates != null) rates.addChoice(button, t) else _root.addView(button)
        }
        rates?.reveal(buttons[activeText])
    }

    fun setSelected(text: String) {
        if (useV2) {
            buttons[_activeText]?.isSelected = false
            buttons[text]?.isSelected = true
            (_root as? PlaybackRateBarV2)?.reveal(buttons[text])
        } else {
            buttons[_activeText]?.applyClassicSelection(false)
            buttons[text]?.applyClassicSelection(true)
        }
        _activeText = text;
    }

    private fun createClassicButton(label: String, selected: Boolean): LinearLayout {
        val margin = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 1.5f, resources.displayMetrics).toInt()
        val width = if (scrollable) LayoutParams.WRAP_CONTENT else 0
        val button = LinearLayout(context)
        button.layoutParams = LayoutParams(width, LayoutParams.MATCH_PARENT).apply {
            if (!scrollable) weight = 1f
            marginStart = margin
            marginEnd = margin
        }
        button.gravity = Gravity.CENTER
        button.applyClassicSelection(selected)
        button.addView(TextView(context).apply {
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 8f)
            text = label
            maxLines = 1
            setTextColor(ContextCompat.getColor(context, R.color.white))
            typeface = ResourcesCompat.getFont(context, R.font.inter_light)
        })
        return button
    }

    private fun LinearLayout.applyClassicSelection(selected: Boolean) {
        val drawable = if (selected) {
            R.drawable.background_slide_up_option_selected
        } else R.drawable.background_slide_up_option
        background = ContextCompat.getDrawable(context, drawable)
        val padding = if (scrollable) 8.dp(resources) else 0
        setPadding(padding, 0, padding, 0)
    }
}
