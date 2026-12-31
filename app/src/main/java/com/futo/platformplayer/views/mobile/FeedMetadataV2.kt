package com.futo.platformplayer.views.mobile

import android.content.Context
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatTextView
import com.futo.platformplayer.getNowDiffMonths
import com.futo.platformplayer.getNowDiffSeconds
import com.futo.platformplayer.getNowDiffYears
import com.futo.platformplayer.secondsInDay
import com.futo.platformplayer.secondsInHour
import com.futo.platformplayer.secondsInMinute
import com.futo.platformplayer.secondsInMonth
import com.futo.platformplayer.secondsInWeek
import com.futo.platformplayer.secondsInYear
import java.time.OffsetDateTime
import kotlin.math.abs

class FeedMetadataV2(context: Context, attrs: AttributeSet) : AppCompatTextView(context, attrs) {
    private var full = ""
    private var count = ""
    private var date: OffsetDateTime? = null
    private var compact: String? = null
    private var measuredFor = -1

    fun bind(label: String, views: String, published: OffsetDateTime?, live: String? = null) {
        full = label
        count = views
        date = published
        compact = live
        contentDescription = label
        updateLabel(width)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        if (width != measuredFor && full.isNotEmpty()) updateLabel(width)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun updateLabel(width: Int) {
        measuredFor = width
        val space = width - compoundPaddingLeft - compoundPaddingRight
        val label = if (space <= 0 || paint.measureText(full) <= space) full else {
            val age = compact ?: date?.let { shortTime(it) }?.also { compact = it }
            when {
                age == null -> full
                count.isEmpty() -> age
                paint.measureText("$count • $age") <= space -> "$count • $age"
                paint.measureText("$count·$age") <= space -> "$count·$age"
                else -> age
            }
        }
        if (text != label) text = label
    }

    private fun shortTime(published: OffsetDateTime): String {
        val diff = published.getNowDiffSeconds()
        val seconds = abs(diff)
        val age = when {
            seconds >= secondsInYear -> Measure(abs(published.getNowDiffYears()).coerceAtLeast(1), MeasureUnit.YEAR)
            seconds >= secondsInMonth -> Measure(abs(published.getNowDiffMonths()).coerceAtLeast(1), MeasureUnit.MONTH)
            seconds >= secondsInWeek -> Measure(seconds / secondsInWeek, MeasureUnit.WEEK)
            seconds >= secondsInDay -> Measure(seconds / secondsInDay, MeasureUnit.DAY)
            seconds >= secondsInHour -> Measure(seconds / secondsInHour, MeasureUnit.HOUR)
            seconds >= secondsInMinute -> Measure(seconds / secondsInMinute, MeasureUnit.MINUTE)
            else -> Measure(seconds, MeasureUnit.SECOND)
        }
        // Some locales use the same narrow symbol for months and minutes.
        val width = if (age.unit == MeasureUnit.MONTH) MeasureFormat.FormatWidth.SHORT else MeasureFormat.FormatWidth.NARROW
        val label = MeasureFormat.getInstance(resources.configuration.locales[0], width).format(age)
        return if (diff < 0) "+$label" else label
    }
}
