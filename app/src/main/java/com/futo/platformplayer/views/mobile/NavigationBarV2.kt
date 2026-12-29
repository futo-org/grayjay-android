package com.futo.platformplayer.views.mobile

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import androidx.constraintlayout.motion.widget.MotionLayout
import androidx.constraintlayout.widget.ConstraintSet
import androidx.core.view.updateLayoutParams
import com.futo.platformplayer.R

class NavigationBarV2(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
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

    companion object {
        fun alignMessages(toast: View) {
            if (!toast.context.usesMobileV2) return
            toast.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                bottomMargin = toast.resources.getDimensionPixelSize(R.dimen.v2_navigation_height)
            }
        }

        fun alignMiniPlayer(player: MotionLayout) {
            if (!player.context.usesMobileV2) return
            val offset = player.resources.getDimensionPixelSize(R.dimen.v2_navigation_height)
            val collapsed = player.getConstraintSet(R.id.collapsed)
            collapsed.setMargin(R.id.touchContainer, ConstraintSet.BOTTOM, offset)
            collapsed.setMargin(R.id.fragview_videodetail, ConstraintSet.BOTTOM, offset)
            player.updateState(R.id.collapsed, collapsed)
        }
    }
}
