package com.futo.platformplayer.views.mobile

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.widget.ImageView
import androidx.core.graphics.withTranslation
import androidx.core.view.isVisible
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy
import com.bumptech.glide.request.RequestOptions
import com.futo.platformplayer.R

internal class AuthorBackdropV2(val avatar: ImageView, private val grid: Boolean = false) {
    private var size = avatar.resources.getDimension(R.dimen.v2_author_backdrop_size)
    private var maskHeight = size
    private val placeholder = (avatar.context.getDrawable(R.drawable.placeholder_channel_thumbnail) as? BitmapDrawable)?.bitmap
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).apply {
        alpha = avatar.resources.getInteger(if (grid) R.integer.v2_grid_backdrop_alpha else R.integer.v2_author_backdrop_alpha)
    }
    private val matrix = Matrix()
    private var artwork: Bitmap? = null
    private var mask: Shader? = null
    private var mirrored = false

    fun draw(canvas: Canvas, width: Int, rtl: Boolean, detailsHeight: Int = 0) {
        // Reuse the image before the avatar's circular clip. A recycled row can still hold a hidden image.
        val bitmap = (avatar.drawable as? BitmapDrawable)?.bitmap
        if (!avatar.isVisible || bitmap == null || bitmap === placeholder || bitmap.isRecycled) {
            clear()
            return
        }
        if (grid) {
            if (width <= 0 || detailsHeight <= 0) return
            val extent = minOf(width * .60f, detailsHeight * 2.35f)
            if (size != extent || maskHeight != detailsHeight.toFloat()) {
                size = extent
                maskHeight = detailsHeight.toFloat()
                mask = null
            }
        }
        if (bitmap !== artwork || mirrored != rtl || mask == null) updateArtwork(bitmap, rtl)
        canvas.withTranslation(if (rtl) 0f else width - size, 0f) {
            drawRect(0f, 0f, size, maskHeight, paint)
        }
    }

    fun clear() {
        if (artwork == null) return
        artwork = null
        paint.shader = null
    }

    private fun updateArtwork(bitmap: Bitmap, rtl: Boolean) {
        val fade = mask?.takeIf { mirrored == rtl } ?: createMask(rtl).also { mask = it }
        // Move baked-in circular edges into the fades while keeping the face in view.
        val extent = 1.15f * size
        val scale = extent / minOf(bitmap.width, bitmap.height)
        val shift = if (grid) size * .10f else (extent - size) / 2f
        val left = (size - bitmap.width * scale) / 2f + (if (rtl) -shift else shift)
        val top = (maskHeight - bitmap.height * scale) / 2f + (if (grid) maskHeight * .025f else -shift)
        // Blend before masking so the faint gradient is rounded to screen colors only once.
        val softened = soften(bitmap, scale, left, top)
        paint.shader = ComposeShader(softened, fade, PorterDuff.Mode.DST_IN)
        artwork = bitmap
        mirrored = rtl
    }

    private fun soften(bitmap: Bitmap, scale: Float, left: Float, top: Float): Shader {
        val step = minOf(size * .005f, scale * .25f)
        fun sample(dx: Float, dy: Float): Shader {
            matrix.setTranslate(left + dx, top + dy)
            matrix.preScale(scale, scale)
            val image = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            image.setLocalMatrix(matrix)
            return ComposeShader(image, quarterWeight, PorterDuff.Mode.DST_IN)
        }
        val wide = 3f * step
        val vertical = ComposeShader(sample(step, wide), sample(-step, -wide), PorterDuff.Mode.ADD)
        val horizontal = ComposeShader(sample(-wide, step), sample(wide, -step), PorterDuff.Mode.ADD)
        return ComposeShader(vertical, horizontal, PorterDuff.Mode.ADD)
    }

    private fun createMask(rtl: Boolean): Shader {
        if (grid) {
            val horizontal = LinearGradient(
                if (rtl) size else 0f, 0f, if (rtl) 0f else size, 0f,
                alphaStops(0, 8, 35, 102, 181, 224, 255, 255, 221, 104, 0),
                floatArrayOf(0f, .11f, .24f, .40f, .55f, .66f, .78f, .89f, .947f, .981f, 1f), Shader.TileMode.CLAMP
            )
            val vertical = LinearGradient(
                0f, 0f, 0f, maskHeight,
                alphaStops(0, 21, 105, 213, 255, 255, 213, 105, 21, 0),
                floatArrayOf(0f, .038f, .105f, .205f, .35f, .55f, .706f, .86f, .955f, 1f), Shader.TileMode.CLAMP
            )
            return ComposeShader(horizontal, vertical, PorterDuff.Mode.DST_IN)
        }
        val horizontal = LinearGradient(
            if (rtl) size else 0f, 0f, if (rtl) 0f else size, 0f,
            alphaStops(0, 20, 133, 224, 255),
            floatArrayOf(0f, .08f, .28f, .46f, .58f), Shader.TileMode.CLAMP
        )
        val vertical = LinearGradient(
            0f, 0f, 0f, size,
            alphaStops(0, 32, 128, 224, 255, 255, 219, 100, 13, 0),
            floatArrayOf(0f, .022f, .06f, .096f, .12f, .34f, .47f, .68f, .88f, 1f), Shader.TileMode.CLAMP
        )
        return ComposeShader(horizontal, vertical, PorterDuff.Mode.DST_IN)
    }

    private fun alphaStops(vararg values: Int): IntArray = values.apply {
        for (i in indices) this[i] = this[i] shl 24
    }

    companion object {
        private val quarterWeight = LinearGradient(
            0f, 0f, 1f, 0f, 0x40000000, 0x40000000, Shader.TileMode.CLAMP
        )

        // Share one decode between the avatar and backdrop. Keep small originals and bound large uploads.
        val imageOptions: RequestOptions = RequestOptions()
            .diskCacheStrategy(DiskCacheStrategy.DATA)
            .override(320)
            .downsample(DownsampleStrategy.CENTER_INSIDE)
            .dontTransform()
            .lock()
    }
}
