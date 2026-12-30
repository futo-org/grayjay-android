package com.futo.platformplayer.views.fields

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.futo.platformplayer.R

enum class Topic(@get:StringRes val title: Int, @get:StringRes val description: Int, @get:DrawableRes val icon: Int, @get:StringRes val actionsTitle: Int = title) {
    APP(R.string.settings_topic_app, R.string.settings_topic_app_description, R.drawable.ic_tabs, R.string.settings_topic_app_actions),
    WATCH(R.string.settings_topic_watch, R.string.settings_topic_watch_description, R.drawable.ic_smart_display),
    FEEDS(R.string.settings_topic_feeds, R.string.settings_topic_feeds_description, R.drawable.ic_subscriptions),
    DATA(R.string.settings_topic_data, R.string.settings_topic_data_description, R.drawable.ic_update, R.string.settings_topic_data_actions),
    ABOUT(R.string.settings_topic_about, R.string.settings_topic_about_description, R.drawable.ic_settings_info_v2),
    MORE(R.string.more, R.string.settings_topic_more_description, R.drawable.ic_more)
}

enum class SettingsActions(@get:StringRes val title: Int? = null, @get:StringRes val description: Int? = null, @get:DrawableRes val icon: Int? = null) {
    DEFAULT,
    ACCOUNT_SUPPORT(R.string.settings_account_support, R.string.settings_account_support_description, R.drawable.ic_help_square)
}

@Target(AnnotationTarget.PROPERTY, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class SettingsTopic(val topic: Topic, val actions: SettingsActions = SettingsActions.DEFAULT)
