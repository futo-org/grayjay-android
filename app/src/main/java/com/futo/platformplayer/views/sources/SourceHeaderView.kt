package com.futo.platformplayer.views.sources

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.util.AttributeSet
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.IdRes
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.bumptech.glide.Glide
import com.futo.platformplayer.R
import com.futo.platformplayer.api.media.platforms.js.SourcePluginConfig
import com.futo.platformplayer.states.StatePlugins
import com.futo.platformplayer.views.mobile.inflateMobileLayout
import com.futo.platformplayer.views.mobile.usesMobileV2
import com.google.android.material.color.MaterialColors

class SourceHeaderView : LinearLayout {
    private val _sourceImage: ImageView;
    private val _sourceTitle: TextView;
    private val _sourcePlatformTag: TextView;
    private val _sourceBy: TextView;
    private val _sourceAuthorID: TextView;
    private val _sourceDescription: TextView;

    private val _sourceVersion: TextView;
    private val _sourcePlatformUrl: TextView;
    private val _sourceRepositoryUrl: TextView;
    private val _sourceScriptUrl: TextView;
    private val _sourceScriptConfig: TextView;
    private val _sourceSignature: TextView;

    private val _sourcePlatformUrlContainer: LinearLayout;

    private var _config : SourcePluginConfig? = null;

    constructor(context: Context, attrs: AttributeSet? = null) : super(context, attrs) {
        inflateMobileLayout(R.layout.view_source_header, R.layout.view_source_header_v2);

        _sourceImage = findViewById(R.id.source_image);
        _sourceTitle = findViewById(R.id.source_title);
        _sourcePlatformTag = findViewById(R.id.text_source_platform_tag);
        _sourceBy = findViewById(R.id.source_by);
        _sourceAuthorID = findViewById(R.id.source_author_id);
        _sourceDescription = findViewById(R.id.source_description);

        _sourceVersion = findViewById(R.id.source_version);
        _sourceRepositoryUrl = findViewById(R.id.source_repo);
        _sourcePlatformUrl = findViewById(R.id.source_platform);
        _sourcePlatformUrlContainer = findViewById(R.id.source_platform_container);
        _sourceScriptUrl = findViewById(R.id.source_script);
        _sourceScriptConfig = findViewById(R.id.source_config);
        _sourceSignature = findViewById(R.id.source_signature);

        _sourceBy.setOnClickListener {
            if(!_config?.authorUrl.isNullOrEmpty())
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(_config?.authorUrl)));
        }
        bindLink(_sourceRepositoryUrl, R.id.source_repo_container) {
            if(!_config?.repositoryUrl.isNullOrEmpty())
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(_config?.repositoryUrl)));
        };
        bindLink(_sourceScriptUrl, R.id.source_script_container) {
            if(!_config?.absoluteScriptUrl.isNullOrEmpty())
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(_config?.absoluteScriptUrl)));
        };
        bindLink(_sourceScriptConfig, R.id.source_config_container) {
            if(!_config?.sourceUrl.isNullOrEmpty())
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(_config?.sourceUrl)));
        }
        bindLink(_sourcePlatformUrl, R.id.source_platform_container) {
            if(!_config?.platformUrl.isNullOrEmpty())
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(_config?.platformUrl)));
        };
    }

    fun loadConfig(config: SourcePluginConfig, script: String?) {
        _config = config;

        val loadedIcon = StatePlugins.instance.getPluginIconOrNull(config.id);
        if(loadedIcon != null)
            loadedIcon.setImageView(_sourceImage);
        else
            Glide.with(_sourceImage)
                .load(config.absoluteIconUrl)
                .into(_sourceImage);

        _sourceTitle.text = config.name;
        val descriptor = if (config.id == com.futo.platformplayer.states.StateDeveloper.DEV_ID) null
            else StatePlugins.instance.getPlugin(config.id);
        val platformName = descriptor?.templateName
            ?: descriptor?.templateId?.let { StatePlugins.instance.getPlugin(it)?.config?.name };
        _sourcePlatformTag.apply {
            text = platformName;
            isVisible = !platformName.isNullOrBlank();
        };
        _sourceBy.text = config.author
        _sourceDescription.text = config.description;
        _sourceVersion.text = config.version.toString();
        _sourceScriptUrl.setSourceUrl(config.absoluteScriptUrl);
        _sourceRepositoryUrl.setSourceUrl(config.repositoryUrl);
        _sourceScriptConfig.setSourceUrl(config.sourceUrl);
        _sourceAuthorID.text = "";

        _sourcePlatformUrl.setSourceUrl(config.platformUrl ?: "");
        if(!config.platformUrl.isNullOrEmpty())
            _sourcePlatformUrlContainer.visibility = VISIBLE;
        else
            _sourcePlatformUrlContainer.visibility = GONE;

        if (context.usesMobileV2) {
            val hasAuthorLink = config.authorUrl.isNotEmpty();
            _sourceBy.paint.isUnderlineText = hasAuthorLink;
            _sourceBy.setTextColor(MaterialColors.getColor(this, if (hasAuthorLink) R.attr.v2SourceLink else R.attr.v2Label));
        } else if(config.authorUrl.isNotEmpty())
            _sourceBy.setTextColor(ContextCompat.getColor(context, R.color.colorPrimary));
        else
            _sourceBy.setTextColor(Color.WHITE);

        if (!config.scriptPublicKey.isNullOrEmpty() && !config.scriptSignature.isNullOrEmpty()) {
            if (script == null) {
                _sourceSignature.setTextColor(MaterialColors.getColor(this, R.attr.v2SignatureUnavailable, context.getColor(R.color.gray_ac)));
                _sourceSignature.text = context.getString(R.string.script_is_not_available);
            } else  if (config.validate(script)) {
                _sourceSignature.setTextColor(MaterialColors.getColor(this, R.attr.v2SignatureValid, Color.GREEN));
                _sourceSignature.text = context.getString(R.string.signature_is_valid);
            } else {
                _sourceSignature.setTextColor(MaterialColors.getColor(this, R.attr.v2SignatureInvalid, Color.RED));
                _sourceSignature.text = context.getString(R.string.signature_is_invalid);
            }
        } else {
            _sourceSignature.setTextColor(MaterialColors.getColor(this, R.attr.v2SignatureInvalid, Color.RED));
            _sourceSignature.text = context.getString(R.string.no_signature_available);
        }
    }

    fun clear() {
        _config = null;
        _sourceTitle.text = "";
        _sourcePlatformTag.isVisible = false;
        _sourceBy.text = ""
        _sourceDescription.text = "";
        _sourceVersion.text = "";
        _sourceScriptUrl.text = "";
        _sourceRepositoryUrl.text = "";
        _sourceAuthorID.text = "";
        _sourcePlatformUrl.text = "";
        _sourcePlatformUrlContainer.visibility = GONE;
    }

    private fun bindLink(value: TextView, @IdRes rowId: Int, listener: View.OnClickListener) {
        value.setOnClickListener(listener);
        if (context.usesMobileV2) {
            value.paint.isUnderlineText = true;
            findViewById<View>(rowId).setOnClickListener(listener);
        }
    }

    private fun TextView.setSourceUrl(url: String?) {
        if (text != url)
            (parent as? HorizontalScrollView)?.scrollTo(0, 0);
        text = url;
    }
}