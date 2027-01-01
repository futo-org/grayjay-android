package com.futo.platformplayer.views.mobile

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatTextView
import com.futo.platformplayer.R
import com.google.android.material.imageview.ShapeableImageView
import kotlin.math.roundToInt

/** A placeholder and its replacement must occupy the same space in each grid column. */
class FeedRowV2(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private var authorBackdrop: AuthorBackdropV2? = null
    private var mediaFrame: View? = null
    private var previewDetails: View? = null
    private var previewActions: VideoActionsV2? = null
    private var recommendationThumbnail: LayoutParams? = null
    private var thumbnailWidth = 0
    private val preview = orientation == VERTICAL
    private val heightRes = if (preview) R.dimen.v2_preview_details_height else R.dimen.v2_feed_row_min_height
    private var base = resources.getDimensionPixelSize(heightRes)
    private var previewInset = resources.getDimensionPixelSize(R.dimen.v2_preview_inset)
    private var windowWidth = resources.configuration.screenWidthDp
    private var smallestWidth = resources.configuration.smallestScreenWidthDp
    private val extraTextSpace = (resources.displayMetrics.density * 76 *
        (resources.configuration.fontScale - 1f).coerceAtLeast(0f)).roundToInt()
    private val previewOutline get() = if (previewInset == 0) ViewOutlineProvider.BOUNDS else ViewOutlineProvider.BACKGROUND

    fun useRecommendationLayout() {
        recommendationThumbnail = (mediaFrame?.parent as? View)?.layoutParams as? LayoutParams ?: return
        thumbnailWidth = resources.getDimensionPixelSize(R.dimen.v2_feed_width)
        setPaddingRelative(paddingStart, paddingTop, resources.getDimensionPixelSize(R.dimen.v2_recommendation_padding_end), paddingBottom)
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        if (!preview && id == R.id.item_video) {
            authorBackdrop = findViewById<ImageView>(R.id.image_channel_thumbnail)?.let(::AuthorBackdropV2)
        }
        val media = findViewById<View>(R.id.player_container) ?: return
        mediaFrame = media
        // Android versions before 12 ignore clipToOutline in XML.
        media.clipToOutline = true
        if (!preview) return

        previewDetails = findViewById<View>(R.id.video_meta) ?: findViewById(R.id.container_info)
        previewActions = findViewById<View>(R.id.container_buttons) as? VideoActionsV2
        // The frame clips the image and progress together, except at the screen edges.
        media.outlineProvider = previewOutline
        val image = media.findViewById<ShapeableImageView>(R.id.image_video_thumbnail)
            ?: media.findViewById<ShapeableImageView>(R.id.image_thumbnail) ?: return
        image.shapeAppearanceModel = image.shapeAppearanceModel.withCornerSize(0f)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateDimensions(newConfig)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // A pooled row may have missed the configuration change while folded.
        updateDimensions(resources.configuration)
    }

    private fun updateDimensions(config: Configuration) {
        if (windowWidth == config.screenWidthDp && smallestWidth == config.smallestScreenWidthDp) return
        windowWidth = config.screenWidthDp
        smallestWidth = config.smallestScreenWidthDp
        base = resources.getDimensionPixelSize(heightRes)
        previewInset = resources.getDimensionPixelSize(R.dimen.v2_preview_inset)
        if (!preview) {
            if (recommendationThumbnail != null) useRecommendationLayout()
            else (mediaFrame?.parent as? View)?.layoutParams?.width = resources.getDimensionPixelSize(R.dimen.v2_feed_width)
        } else if (mediaFrame != null) {
            setPadding(previewInset, paddingTop, previewInset, paddingBottom)
            mediaFrame?.outlineProvider = previewOutline
            previewActions?.layoutParams?.width = resources.getDimensionPixelSize(R.dimen.v2_preview_actions_width)
            val gutter = resources.getDimensionPixelSize(R.dimen.v2_row_gutter)
            previewDetails?.apply { setPadding(gutter, paddingTop, gutter, paddingBottom) }
        }
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        recommendationThumbnail?.let {
            it.width = if (smallestWidth >= 600 && width > 0) minOf(thumbnailWidth, width / 2) else thumbnailWidth
            it.gravity = if (it.width < thumbnailWidth) Gravity.CENTER_VERTICAL else Gravity.TOP
        }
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
