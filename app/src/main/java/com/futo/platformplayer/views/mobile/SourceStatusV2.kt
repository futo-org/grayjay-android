package com.futo.platformplayer.views.mobile

import android.widget.TextView
import androidx.annotation.StringRes
import com.futo.platformplayer.R
import com.google.android.material.color.MaterialColors

fun TextView.setSourceStatus(@StringRes status: Int) {
    setText(status)
    if (context.usesMobileV2) {
        val color = when (status) {
            R.string.update_available_exclamation -> R.attr.v2SourceUpdate
            R.string.source_logged_in -> R.attr.v2SourceSignedIn
            else -> R.attr.v2SourceStatus
        }
        setTextColor(MaterialColors.getColor(this, color))
    } else {
        val highlighted = status == R.string.update_available_exclamation || status == R.string.source_logged_in
        setTextColor(context.getColor(if (highlighted) R.color.light_blue_400 else R.color.gray_ac))
        typeface = resources.getFont(if (highlighted) R.font.inter_regular else R.font.inter_extra_light)
    }
}
