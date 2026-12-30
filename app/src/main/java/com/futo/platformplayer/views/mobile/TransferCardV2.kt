package com.futo.platformplayer.views.mobile

import android.content.Context
import android.graphics.Rect
import android.text.Layout
import android.text.method.TransformationMethod
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.text.buildSpannedString
import androidx.core.text.inSpans
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import com.futo.platformplayer.R
import com.futo.platformplayer.dp
import com.google.android.material.color.MaterialColors
import kotlin.math.ceil

class TransferCardV2(context: Context, attrs: AttributeSet) : FrameLayout(context, attrs) {
    private lateinit var artwork: FrameLayout
    private lateinit var shade: TransferShadeV2
    private lateinit var content: LinearLayout
    private lateinit var stats: View
    private lateinit var title: TextView
    private lateinit var metadata: LinearLayout
    private lateinit var author: TextView
    private lateinit var format: TextView
    private lateinit var dot: View
    private lateinit var progress: View
    private lateinit var cancel: TextView
    private lateinit var status: TextView
    private val overlayBounds = Rect()
    private val largeText = resources.configuration.fontScale > 1.2f

    override fun onFinishInflate() {
        super.onFinishInflate()
        clipToOutline = true
        artwork = findViewById(R.id.layout_video_thumbnail)
        shade = TransferShadeV2(artwork)
        content = findViewById(R.id.transfer_content)
        stats = findViewById(R.id.transfer_stats)
        title = findViewById(R.id.downloaded_video_name)
        metadata = findViewById(R.id.transfer_metadata)
        author = findViewById(R.id.downloaded_author)
        format = findViewById(R.id.downloaded_video_info)
        dot = findViewById(R.id.transfer_separator)
        progress = findViewById(R.id.download_video_progress)
        cancel = findViewById(R.id.download_cancel)
        status = findViewById(R.id.download_video_state)
        findViewById<TextView>(R.id.downloaded_video_size).transformationMethod =
            TransferSize(MaterialColors.getColor(this, R.attr.v2TransferUnit))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val available = width - content.paddingStart - content.paddingEnd
        val compact = largeText || width < 332.dp(resources)
        val gap = (if (compact) 6 else 8).dp(resources)
        val limit = if (compact) 3 else 2
        if (title.maxLines != limit) title.maxLines = limit
        val buttonWidth = (if (progress.isVisible) 68 else 88).dp(resources)
        if (cancel.minWidth != buttonWidth) cancel.minWidth = buttonWidth

        stats.measure(MeasureSpec.makeMeasureSpec(available.coerceAtLeast(0), MeasureSpec.AT_MOST), MeasureSpec.UNSPECIFIED)
        val inset = stats.measuredWidth + gap
        title.endInset(inset)
        title.measure(exact(available - inset), MeasureSpec.UNSPECIFIED)

        // Once the title clears the two corner values, metadata can use the full row.
        val metadataTop = title.measuredHeight + (metadata.layoutParams as MarginLayoutParams).topMargin
        val indent = if (metadataTop >= stats.measuredHeight) 0 else inset
        metadata.endInset(indent)
        author.isVisible = author.text.isNotEmpty()
        format.isVisible = format.text.isNotEmpty()
        metadata.isVisible = author.isVisible || format.isVisible
        val inline = author.naturalWidth() + format.naturalWidth() + 16.dp(resources) <= available - indent
        dot.isVisible = inline && author.isVisible && format.isVisible
        metadata.orientation = if (inline) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL

        // Measure the text first so the artwork's intrinsic dimensions never stretch a card.
        content.measure(exact(width), heightMeasureSpec)
        val height = content.measuredHeight
        val imageWidth = maxOf(width * .655f, height * 2.08f).coerceAtMost(width * .95f)
        artwork.measure(exact(ceil(imageWidth).toInt()), exact(height))
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val overlay = if (progress.isVisible) progress else status
        overlay.getDrawingRect(overlayBounds)
        offsetDescendantRectToMyCoords(overlay, overlayBounds)
        if (progress.isVisible) {
            shade.update(meter = overlayBounds.centerY())
        } else {
            val long = status.lineCount > 1 || (status.layout?.getLineWidth(0) ?: 0f) > width / 2f
            shade.update(textBottom = if (long) overlayBounds.bottom else overlayBounds.top)
        }
    }

    private fun View.endInset(value: Int) {
        if ((layoutParams as MarginLayoutParams).marginEnd != value) {
            updateLayoutParams<MarginLayoutParams> { marginEnd = value }
        }
    }

    private fun TextView.naturalWidth() = Layout.getDesiredWidth(text, paint)
    private fun exact(value: Int) = MeasureSpec.makeMeasureSpec(value.coerceAtLeast(0), MeasureSpec.EXACTLY)
}

private class TransferSize(private val unitColor: Int) : TransformationMethod {
    override fun getTransformation(source: CharSequence, view: View): CharSequence {
        val unit = source.indexOfFirst { it.isLetter() }
        if (unit <= 0) return source
        return buildSpannedString {
            append(source, 0, unit)
            append('\u2009')
            inSpans(RelativeSizeSpan(.79f), ForegroundColorSpan(unitColor)) {
                append(source, unit, source.length)
            }
        }
    }

    override fun onFocusChanged(view: View, sourceText: CharSequence, focused: Boolean, direction: Int, previouslyFocusedRect: Rect?) = Unit
}
