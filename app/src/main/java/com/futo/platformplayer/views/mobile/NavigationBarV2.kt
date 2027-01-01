package com.futo.platformplayer.views.mobile

import android.animation.RectEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import androidx.constraintlayout.motion.widget.MotionLayout
import androidx.constraintlayout.widget.ConstraintSet
import androidx.core.view.children
import androidx.core.view.updateLayoutParams
import com.futo.platformplayer.R
import com.futo.platformplayer.dp

class NavigationBarV2(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private val indicator = requireNotNull(context.getDrawable(R.drawable.v2_chip_active))
    private val origin = Rect()
    private val target = Rect()
    private val slide = ValueAnimator.ofObject(RectEvaluator(Rect()), origin, target).apply {
        duration = 300L
        interpolator = AccelerateDecelerateInterpolator()
        addUpdateListener {
            indicator.bounds = it.animatedValue as Rect
            invalidate()
        }
    }
    private var selectedTab: View? = null

    fun updateSlots(): Int {
        val gutter = resources.getDimensionPixelSize(R.dimen.v2_navigation_gutter)
        val start = startInset(resources, gutter)
        updateLayoutParams<ViewGroup.MarginLayoutParams> {
            marginStart = start
            marginEnd = gutter
        }

        val width = resources.configuration.screenWidthDp
        if (isLargeTablet(resources)) return 8
        return if (isWide(resources)) (width / 120).coerceIn(6, 7) else (width / 60).coerceIn(1, 8)
    }

    override fun onViewAdded(child: View) {
        super.onViewAdded(child)
        if (child is Space) {
            // The classic menu supplies its own spacers. The inset bar fills the row with tap targets.
            child.visibility = GONE
            return
        }

        val label = child.findViewById<TextView>(R.id.text_button)
        val labelWidth = label.paint.measureText(label.text.toString()) / resources.displayMetrics.density
        child.layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, (labelWidth + 12f).coerceIn(56f, 84f))
    }

    override fun childDrawableStateChanged(child: View) {
        super.childDrawableStateChanged(child)
        if (child.isSelected || child === selectedTab) invalidate()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val tab = selectedTab ?: return
        if (changed || tab.parent !== this || target.left != tab.left || target.right != tab.right) {
            slide.cancel()
            selectedTab = null
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        // Read selection after all tabs have updated, including when More represents a hidden tab.
        if (selectedTab?.isSelected != true || selectedTab?.visibility != VISIBLE) {
            moveIndicator(children.firstOrNull { it.isSelected && it.visibility == VISIBLE })
        }
        if (selectedTab != null) indicator.draw(canvas)
        super.dispatchDraw(canvas)
    }

    override fun onDetachedFromWindow() {
        slide.cancel()
        selectedTab = null
        super.onDetachedFromWindow()
    }

    private fun moveIndicator(tab: View?) {
        val previous = selectedTab
        selectedTab = tab
        slide.cancel()
        if (tab == null) return

        tab.getHitRect(target)
        if (previous != null && isAttachedToWindow && ValueAnimator.areAnimatorsEnabled()) {
            origin.set(indicator.bounds)
            slide.start()
        } else {
            indicator.bounds = target
        }
    }

    companion object {
        fun isWide(resources: Resources) = resources.configuration.screenWidthDp >= 720 || MobileGridV2.supportsPanes(resources.configuration)

        private fun isLargeTablet(resources: Resources) = resources.configuration.smallestScreenWidthDp >= 600 &&
                resources.configuration.screenWidthDp >= 1000

        fun startInset(resources: Resources, gutter: Int): Int {
            if (!isWide(resources)) return gutter
            val width = resources.displayMetrics.widthPixels
            val maxWidth = if (isLargeTablet(resources)) 520 else 448
            return maxOf(width / 2, width - gutter - maxWidth.dp(resources))
        }

        fun alignMessages(toast: View) {
            if (!toast.context.usesMobileV2) return
            toast.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                bottomMargin = toast.resources.getDimensionPixelSize(R.dimen.v2_navigation_height)
            }
        }

        fun alignMiniPlayer(player: MotionLayout) {
            if (!player.context.usesMobileV2) return
            val offset = player.resources.getDimensionPixelSize(R.dimen.v2_navigation_height)
            val gutter = player.resources.getDimensionPixelSize(R.dimen.v2_navigation_gutter)
            val start = startInset(player.resources, gutter)
            val collapsed = player.getConstraintSet(R.id.collapsed)
            for (id in intArrayOf(R.id.touchContainer, R.id.fragview_videodetail)) {
                collapsed.constrainWidth(id, ConstraintSet.MATCH_CONSTRAINT)
                collapsed.setMargin(id, ConstraintSet.START, start)
                collapsed.setMargin(id, ConstraintSet.END, gutter)
                collapsed.setMargin(id, ConstraintSet.BOTTOM, offset)
            }
            // The touch anchor sits behind the player and would fill its rounded corners.
            collapsed.setAlpha(R.id.touchContainer, 0f)
            player.updateState(R.id.collapsed, collapsed)
        }
    }
}
