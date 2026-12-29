package com.futo.platformplayer.views.mobile

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import com.futo.platformplayer.R

class PostThumbnailV2(context: Context, attrs: AttributeSet) : FrameLayout(context, attrs) {
    private lateinit var photo: View
    private lateinit var count: View

    override fun onFinishInflate() {
        super.onFinishInflate()
        photo = findViewById(R.id.image_image)
        count = findViewById(R.id.layout_image_count)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (photo.visibility == GONE || count.visibility == GONE) return

        // Put the count below the photo if it would cover most of a panorama or spill past a portrait.
        val inset = (count.layoutParams as LayoutParams).bottomMargin
        if (photo.measuredWidth >= count.measuredWidth + 2 * inset &&
            photo.measuredHeight >= 2 * (count.measuredHeight + inset)) return

        val captionHeight = count.measuredHeight + 2 * inset
        measureChildWithMargins(photo, widthMeasureSpec, 0, heightMeasureSpec, captionHeight)
        setMeasuredDimension(measuredWidth, resolveSize(photo.measuredHeight + captionHeight, heightMeasureSpec))
    }
}
