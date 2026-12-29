package com.futo.platformplayer.views.mobile

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout
import com.futo.platformplayer.R
import com.futo.platformplayer.dp
import com.futo.platformplayer.views.pills.PillButton

class CommentActionsV2(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    override fun onFinishInflate() {
        super.onFinishInflate()
        findViewById<View>(R.id.pill_rating_surface).setBackgroundResource(R.drawable.v2_comment_button)
        for (id in listOf(R.id.layout_like, R.id.layout_dislike)) {
            findViewById<View>(id).apply {
                setBackgroundResource(R.drawable.v2_comment_vote)
                compact()
            }
        }
        findViewById<PillButton>(R.id.button_replies).root.apply {
            setBackgroundResource(R.drawable.v2_comment_button)
            compact()
        }
        findViewById<PillButton>(R.id.image_copy)?.root?.compact()
    }

    private fun View.compact() {
        minimumHeight = 44.dp(resources)
        minimumWidth = 44.dp(resources)
        val horizontal = 6.dp(resources)
        setPadding(horizontal, 0, horizontal, 0)
    }
}
