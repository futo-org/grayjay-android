package com.futo.platformplayer.views.mobile

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatTextView
import com.futo.platformplayer.R
import com.google.android.material.imageview.ShapeableImageView
import kotlin.math.roundToInt

/** A placeholder and its replacement must occupy the same space in each grid column. */
class FeedRowV2(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private var authorBackdrop: AuthorBackdropV2? = null
    private val preview = orientation == VERTICAL
    private val previewInset = resources.getDimensionPixelSize(R.dimen.v2_preview_inset)
    private val base = resources.getDimensionPixelSize(
        if (preview) R.dimen.v2_preview_details_height else R.dimen.v2_feed_row_min_height
    )
    private val extraTextSpace = (resources.displayMetrics.density * 76 *
        (resources.configuration.fontScale - 1f).coerceAtLeast(0f)).roundToInt()

    override fun onFinishInflate() {
        super.onFinishInflate()
        if (!preview && id == R.id.item_video) {
            authorBackdrop = findViewById<ImageView>(R.id.image_channel_thumbnail)?.let(::AuthorBackdropV2)
        }
        val media = findViewById<View>(R.id.player_container) ?: return
        // Android versions before 12 ignore clipToOutline in XML.
        media.clipToOutline = true
        if (!preview || previewInset != 0) return

        val image = media.findViewById<ShapeableImageView>(R.id.image_video_thumbnail)
            ?: media.findViewById<ShapeableImageView>(R.id.image_thumbnail) ?: return
        media.setBackgroundResource(R.color.v2_surface)
        image.shapeAppearanceModel = image.shapeAppearanceModel.withCornerSize(0f)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val media = if (preview) ((width - previewInset * 2) * 9f / 16).roundToInt() else 0
        val height = resolveSize(base + extraTextSpace + media, heightMeasureSpec)
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }

    override fun onDescendantInvalidated(child: View, target: View) {
        super.onDescendantInvalidated(child, target)
        // The avatar can finish loading without another layout pass.
        if (target === authorBackdrop?.avatar) invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        authorBackdrop?.draw(canvas, width, layoutDirection == LAYOUT_DIRECTION_RTL)
        super.dispatchDraw(canvas)
    }

    override fun onDetachedFromWindow() {
        authorBackdrop?.clear()
        super.onDetachedFromWindow()
    }
}

/** Only show complete lines when a fixed-height feed row has several text blocks. */
class FeedExcerptV2(context: Context, attrs: AttributeSet) : AppCompatTextView(context, attrs) {
    private val limit = maxLines.takeIf { it > 0 } ?: Int.MAX_VALUE

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            val height = MeasureSpec.getSize(heightMeasureSpec) - compoundPaddingTop - compoundPaddingBottom
            val lines = ((height + lineSpacingExtra.roundToInt()) / lineHeight).coerceIn(1, limit)
            if (maxLines != lines) maxLines = lines
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
