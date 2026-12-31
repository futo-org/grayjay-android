package com.futo.platformplayer.views.sources

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.futo.platformplayer.R
import com.futo.platformplayer.api.media.platforms.js.SourcePluginConfig
import com.google.android.material.color.MaterialColors

object SourceInstallReview {
    data class Permission(val icon: Int, val title: String, val description: String, val values: List<String>)

    fun permissions(context: Context, config: SourcePluginConfig): List<Permission> = buildList {
        if (config.allowUrls.isNotEmpty()) add(Permission(R.drawable.ic_language,
            context.getString(R.string.url_access), context.getString(if (config.allowUrls.any { it.contains("://") }) R.string.plugin_url_access_description
                else R.string.the_plugin_will_have_access_to_the_following_domains), config.allowUrls))
        config.authentication?.let { auth ->
            add(Permission(R.drawable.ic_language, context.getString(R.string.plugin_authentication_urls), "",
                listOfNotNull(auth.loginUrl, auth.completionUrl)))
        }
        if (config.allowEval) add(Permission(R.drawable.ic_code, context.getString(R.string.eval_access),
            context.getString(R.string.the_plugin_will_have_access_to_eval_capability_remote_injection), emptyList()))
    }

    fun bind(view: View, config: SourcePluginConfig, script: String) {
        val context = view.context
        view.findViewById<SourceHeaderView>(R.id.source_header).loadConfig(config, script)
        view.findViewById<LinearLayout>(R.id.source_permissions).apply {
            removeAllViews()
            permissions(context, config).forEach { permission ->
                addView(SourceInfoView(context, permission.icon, permission.title, permission.description, permission.values, true))
            }
        }
        val warnings = config.getWarnings(script)
        view.findViewById<LinearLayout>(R.id.source_warnings).apply {
            removeAllViews()
            val warningColor = MaterialColors.getColor(this, R.attr.v2Error, context.getColor(R.color.pastel_red))
            warnings.forEach { (title, description) ->
                addView(SourceInfoView(context, R.drawable.ic_security_pred, title, description)
                    .withDescriptionColor(warningColor))
            }
        }
        view.findViewById<View>(R.id.container_source_warnings).isVisible = warnings.isNotEmpty()
    }
}
