package com.futo.platformplayer.views.mobile

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.marginBottom
import androidx.core.view.marginTop
import com.futo.platformplayer.R
import kotlin.math.roundToInt

class PostGalleryV2(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private val preferredHeight = resources.getDimensionPixelSize(R.dimen.v2_post_photo_height)
    private lateinit var author: View
    private lateinit var title: TextView
    private lateinit var description: TextView
    private lateinit var media: View
    private lateinit var photos: LinearLayout
    private lateinit var reactions: View

    override fun onFinishInflate() {
        super.onFinishInflate()
        author = findViewById(R.id.post_author)
        title = findViewById(R.id.text_title)
        description = findViewById(R.id.text_description)
        media = findViewById(R.id.post_media)
        photos = findViewById(R.id.layout_images)
        photos.setOnClickListener { (parent as? View)?.callOnClick() }
        reactions = findViewById(R.id.post_reactions)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (photos.visibility != GONE && MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            fun heightOf(child: View): Int {
                if (child.visibility == GONE) return 0
                measureChildWithMargins(child, widthMeasureSpec, 0, heightMeasureSpec, 0)
                return child.measuredHeight + child.marginTop + child.marginBottom
            }

            // Reserve at least one full line of the excerpt before sizing the photos.
            val available = MeasureSpec.getSize(heightMeasureSpec) - heightOf(author) - heightOf(title) -
                heightOf(reactions) - description.lineHeight - photos.marginTop
            val height = available.coerceIn(0, preferredHeight)
            media.layoutParams.height = height + photos.marginTop
            for (i in 0 until photos.childCount) {
                val image = photos.getChildAt(i) as? ImageView ?: continue
                val photo = image.drawable ?: continue
                if (photo.intrinsicWidth > 0 && photo.intrinsicHeight > 0) {
                    image.layoutParams.width = (height * photo.intrinsicWidth.toFloat() / photo.intrinsicHeight).roundToInt()
                }
            }
        } else {
            media.layoutParams.height = LayoutParams.WRAP_CONTENT
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
