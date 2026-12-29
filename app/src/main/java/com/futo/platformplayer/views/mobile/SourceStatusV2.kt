package com.futo.platformplayer.views.mobile

import android.widget.TextView
import com.futo.platformplayer.R

fun TextView.styleSourceStatus(highlighted: Boolean) {
    setTextColor(context.getColor(if (highlighted) R.color.light_blue_400 else R.color.gray_ac))
    typeface = resources.getFont(if (highlighted || context.usesMobileV2) R.font.inter_regular else R.font.inter_extra_light)
}
