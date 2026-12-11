package com.futo.platformplayer.views.adapters

import android.content.Context
import android.content.res.ColorStateList
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import com.bumptech.glide.Glide
import com.futo.platformplayer.R
import com.futo.platformplayer.api.media.IPlatformClient
import com.futo.platformplayer.api.media.platforms.js.JSClient
import com.futo.platformplayer.api.media.platforms.js.SourcePluginDescriptor
import com.futo.platformplayer.constructs.Event0
import com.futo.platformplayer.constructs.Event1
import com.futo.platformplayer.states.StatePlugins

class DisabledSourceView : LinearLayout {
    private val _root: LinearLayout;
    private val _imageSource: ImageView;
    private val _textSource: TextView;
    private val _textSourceSubtitle: TextView;

    private val _buttonAdd: LinearLayout;

    val onClick = Event0();
    val onAdd = Event1<IPlatformClient>();
    var source: IPlatformClient? = null
        private set;

    private constructor(context: Context) : super(context) {
        inflate(context, R.layout.list_source_disabled, this);

        _root = findViewById<LinearLayout>(R.id.root);
        _imageSource = findViewById(R.id.image_source);
        _textSource = findViewById(R.id.text_source);
        _textSourceSubtitle = findViewById(R.id.text_source_subtitle);
        _buttonAdd = findViewById(R.id.button_add);

        _root.setOnClickListener { onClick.emit(); };
    }

    constructor(context: Context, client: IPlatformClient) : this(context) {
        source = client;
        client.icon?.setImageView(_imageSource, R.drawable.ic_sources);
        val descriptor = (client as? JSClient)?.descriptor;
        val platformName = descriptor?.templateName
            ?: descriptor?.templateId?.let { StatePlugins.instance.getPlugin(it)?.config?.name };
        findViewById<TextView>(R.id.text_source_platform_tag).apply {
            text = platformName;
            isVisible = !platformName.isNullOrBlank();
        };

        _textSource.text = client.name;

        if (client is JSClient && StatePlugins.instance.hasUpdateAvailable(client.config)) {
            _textSourceSubtitle.isVisible = true
            _textSourceSubtitle.text = context.getString(R.string.update_available_exclamation)
            _textSourceSubtitle.setTextColor(context.getColor(R.color.light_blue_400))
            _textSourceSubtitle.typeface = resources.getFont(R.font.inter_regular)
        } else {
            _textSourceSubtitle.isVisible = platformName.isNullOrBlank()
            _textSourceSubtitle.text = context.getString(R.string.tap_to_open)
            _textSourceSubtitle.setTextColor(context.getColor(R.color.gray_ac))
            _textSourceSubtitle.typeface = resources.getFont(R.font.inter_extra_light)
        }

        _buttonAdd.setOnClickListener { onAdd.emit(client) }
    }

    constructor(context: Context, template: SourcePluginDescriptor) : this(context) {
        val icon = StatePlugins.instance.getPluginIconOrNull(template.config.id);
        if (icon != null) icon.setImageView(_imageSource, R.drawable.ic_sources);
        else Glide.with(_imageSource).load(template.config.absoluteIconUrl)
            .placeholder(R.drawable.ic_sources).error(R.drawable.ic_sources).into(_imageSource);
        tag = template.config.id;
        _textSource.text = template.config.name;
        _textSourceSubtitle.setText(R.string.plugin_create_source_hint);
        findViewById<TextView>(R.id.text_source_action).setText(R.string.create);
        _buttonAdd.backgroundTintList = ColorStateList.valueOf(context.getColor(R.color.purple_500));
        _buttonAdd.setOnClickListener { onClick.emit(); };
    }
}
