package com.futo.platformplayer.views.others

import android.content.Context
import android.util.AttributeSet
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.futo.platformplayer.R
import com.futo.platformplayer.constructs.Event0
import com.futo.platformplayer.constructs.Event1
import com.futo.platformplayer.views.mobile.inflateMobileLayout
import com.futo.platformplayer.views.mobile.usesMobileV2

class RadioView : LinearLayout {
    private val _root: FrameLayout;
    private val _textTag: TextView;
    private var _text: String = "";
    private var _selected: Boolean = false;
    private var _handleClick: Boolean = true;

    val selected get() = _selected;
    var onClick = Event0();
    var onLongClick = Event0();
    var onSelectedChange = Event1<Boolean>();

    constructor(context: Context, attrs: AttributeSet? = null) : super(context, attrs) {
        inflateMobileLayout(R.layout.view_tag, R.layout.view_tag_mobile_v2);
        _root = findViewById(R.id.root);
        _textTag = findViewById(R.id.text_tag);
        _root.setOnClickListener {
            onClick.emit();
            if (_handleClick) {
                setIsSelected(!_selected)
            }
        };
        _root.setOnLongClickListener {
            onLongClick.emit();
            if (_handleClick) {
                setIsSelected(!_selected)
            }
            return@setOnLongClickListener true;
        }

        updateSelectionStyle(false)
    }

    fun setInfo(text: String, selected: Boolean) {
        _text = text;
        _textTag.text = text;
        setIsSelected(selected);
    }

    fun setIsSelected(selected: Boolean) {
        val changed = _selected != selected;
        if (!changed) {
            return;
        }

        _selected = selected;
        updateSelectionStyle(selected)
        onSelectedChange.emit(_selected);
    }

    fun setHandleClick(handleClick: Boolean) {
        _handleClick = handleClick;
    }

    private fun updateSelectionStyle(selected: Boolean) {
        if (context.usesMobileV2) {
            _root.isSelected = selected
        } else {
            _root.setBackgroundResource(
                if (selected) R.drawable.background_radio_selected else R.drawable.background_radio_unselected
            )
            _textTag.setTextColor(ContextCompat.getColor(context, if (selected) R.color.white else R.color.gray_67))
        }
    }
}