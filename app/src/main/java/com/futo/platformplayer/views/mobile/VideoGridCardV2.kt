package com.futo.platformplayer.views.mobile

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.View
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.graphics.withTranslation
import androidx.core.view.marginBottom
import androidx.core.view.marginEnd
import com.futo.platformplayer.R

class VideoGridCardV2(context: Context, attrs: AttributeSet) : ConstraintLayout(context, attrs) {
    private lateinit var media: View
    private lateinit var details: View
    private lateinit var actions: View
    private lateinit var badge: View
    private lateinit var backdrop: AuthorBackdropV2

    override fun onFinishInflate() {
        super.onFinishInflate()
        media = findViewById(R.id.player_container)
        details = findViewById(R.id.video_meta)
        actions = findViewById(R.id.container_buttons)
        badge = findViewById(R.id.grid_badge)
        backdrop = AuthorBackdropV2(findViewById(R.id.image_channel_thumbnail), grid = true)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        // Long durations and large fonts can fill the gap beside the actions.
        val overlap = if (layoutDirection == LAYOUT_DIRECTION_RTL) badge.right > actions.left else badge.left < actions.right
        val y = if (overlap) badge.marginEnd else media.height - badge.height - badge.marginBottom
        badge.offsetTopAndBottom(y - badge.top)
    }

    override fun onDescendantInvalidated(child: View, target: View) {
        super.onDescendantInvalidated(child, target)
        if (target === backdrop.avatar) invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        canvas.withTranslation(media.left.toFloat(), details.top.toFloat()) {
            backdrop.draw(this, media.width, layoutDirection == LAYOUT_DIRECTION_RTL, details.height)
        }
        super.dispatchDraw(canvas)
    }

    override fun onDetachedFromWindow() {
        backdrop.clear()
        super.onDetachedFromWindow()
    }
}
