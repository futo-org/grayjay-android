package com.futo.platformplayer.views.adapters

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView.ViewHolder
import com.futo.platformplayer.R
import com.futo.platformplayer.api.media.IPlatformClient
import com.futo.platformplayer.api.media.platforms.js.JSClient
import com.futo.platformplayer.constructs.Event1
import com.futo.platformplayer.states.StatePlugins

class EnabledSourceViewHolder : ViewHolder {
    private val _imageSource: ImageView;
    private val _textSource: TextView;
    private val _textSourceSubtitle: TextView;
    private val _imageDragDrop: ImageView;
    private val _buttonRemove: LinearLayout;

    var onRemove = Event1<IPlatformClient>();
    var onClick = Event1<IPlatformClient>();
    var source: IPlatformClient? = null
        private set

    @SuppressLint("ClickableViewAccessibility")
    constructor(view: View, touchHelper: ItemTouchHelper) : super(view) {
        _imageSource = view.findViewById(R.id.image_source);
        _textSource = view.findViewById(R.id.text_source);
        _textSourceSubtitle = itemView.findViewById(R.id.text_source_subtitle);
        _imageDragDrop = view.findViewById(R.id.image_drag_drop);
        _buttonRemove = view.findViewById(R.id.button_remove);
        val root = view.findViewById<LinearLayout>(R.id.root);

        root.setOnClickListener {
            source?.let { onClick.emit(it); };
        };

        _imageDragDrop.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_DOWN) {
                touchHelper.startDrag(this);
            }

            false
        };

        _buttonRemove.setOnClickListener {
            source?.let { onRemove.emit(it); };
        };
    }

    fun setCanRemove(canRemove: Boolean) {
        _buttonRemove.visibility = if (canRemove) { View.VISIBLE } else { View.GONE };
    }

    fun bind(client: IPlatformClient) {
        client.icon?.setImageView(_imageSource);

        _textSource.text = client.name
        val plugin = client as? JSClient
        val descriptor = plugin?.descriptor
        val platformName = descriptor?.templateName
            ?: descriptor?.templateId?.let { StatePlugins.instance.getPlugin(it)?.config?.name };
        itemView.findViewById<TextView>(R.id.text_source_platform_tag).apply {
            text = platformName;
            isVisible = !platformName.isNullOrBlank();
        };

        val subtitle = when {
            plugin != null && StatePlugins.instance.hasUpdateAvailable(plugin.config) -> R.string.update_available_exclamation
            plugin?.isLoggedIn == true -> R.string.source_logged_in
            plugin?.config?.authentication != null -> R.string.source_login_available
            else -> R.string.tap_to_open
        }
        val highlighted = subtitle == R.string.update_available_exclamation || subtitle == R.string.source_logged_in
        _textSourceSubtitle.apply {
            isVisible = subtitle != R.string.tap_to_open || platformName.isNullOrBlank()
            setText(subtitle)
            setTextColor(context.getColor(if (highlighted) R.color.light_blue_400 else R.color.gray_ac))
            typeface = resources.getFont(if (highlighted) R.font.inter_regular else R.font.inter_extra_light)
        }

        source = client
    }
}
