package com.futo.platformplayer.views.mobile

import android.content.Context
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.LayoutRes
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.futo.platformplayer.R
import com.futo.platformplayer.tv.TvMode
import com.futo.platformplayer.views.fields.FieldForm

object MobileUiV2 {
    private const val PREFERENCES = "mobile_appearance"
    private const val LAYOUT_V2 = "layout_v2"

    fun applyTo(activity: AppCompatActivity) {
        // Keep one layout for the activity lifetime, including cached feed rows and the player.
        if (!TvMode.isEnabled(activity) && preferences(activity).getBoolean(LAYOUT_V2, false)) {
            activity.theme.applyStyle(R.style.MobileUiV2, true)
        }
    }

    fun addLayoutSetting(form: FieldForm, group: LinearLayout? = null) {
        val context = form.context
        if (TvMode.isEnabled(context)) return

        val container = group ?: form.findViewById<LinearLayout>(R.id.field_form_root)
        val picker = LayoutInflater.from(context).inflate(R.layout.view_layout_setting_v2, container, false)
        val toggle = picker.findViewById<SwitchCompat>(R.id.mobile_layout_toggle)
        if (context.usesMobileV2) {
            toggle.trackTintList = null
            toggle.setTrackResource(R.drawable.v2_switch_track)
        }
        val prefs = preferences(context)
        toggle.isChecked = prefs.getBoolean(LAYOUT_V2, false)
        val description = if (group != null) picker.findViewById<TextView>(R.id.mobile_layout_description) else null
        fun showSelection(checked: Boolean) {
            description?.setText(if (checked) R.string.settings_next_layout_v2 else R.string.settings_next_layout_classic)
        }
        showSelection(toggle.isChecked)
        description?.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        toggle.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean(LAYOUT_V2, checked).apply()
            showSelection(checked)
        }
        if (group != null) {
            picker.setOnClickListener { toggle.performClick() }
            group.addView(picker, 0)
            return
        }
        container.addView(picker, container.indexOfChild(form.findViewById(R.id.field_form_container)))
        form.findViewById<EditText>(R.id.edit_search).doAfterTextChanged { query ->
            picker.isVisible = query.isNullOrBlank() ||
                toggle.text.contains(query.toString(), ignoreCase = true)
        }
    }

    private fun preferences(context: Context) =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
}

val Context.usesMobileV2: Boolean
    get() {
        val flag = TypedValue()
        return theme.resolveAttribute(R.attr.grayjayMobileUiV2, flag, true) &&
            flag.data != 0 && !TvMode.isEnabled(this)
    }

@LayoutRes
fun Context.mobileLayout(@LayoutRes classic: Int, @LayoutRes v2: Int): Int =
    if (usesMobileV2) v2 else classic

fun LayoutInflater.inflateMobileLayout(
    @LayoutRes classic: Int,
    @LayoutRes v2: Int,
    root: ViewGroup?,
    attachToRoot: Boolean = root != null
): View = inflate(context.mobileLayout(classic, v2), root, attachToRoot)

fun ViewGroup.inflateMobileLayout(
    @LayoutRes classic: Int,
    @LayoutRes v2: Int,
    attachToRoot: Boolean = true
): View = LayoutInflater.from(context).inflateMobileLayout(classic, v2, this, attachToRoot)
