package com.futo.platformplayer.views.mobile

import android.util.Size
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.TooltipCompat
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintLayout.LayoutParams as Constraints
import androidx.constraintlayout.widget.ConstraintSet.PARENT_ID
import androidx.constraintlayout.widget.ConstraintSet.UNSET
import androidx.core.view.isVisible
import androidx.core.view.marginBottom
import androidx.core.view.marginTop
import androidx.core.view.updateLayoutParams
import androidx.core.widget.NestedScrollView
import com.futo.platformplayer.R
import com.futo.platformplayer.dp
import com.futo.platformplayer.views.video.FutoVideoPlayer

internal class PlaybackPaneV2(root: ConstraintLayout, private val header: LinearLayout) : NestedScrollView(root.context) {
    private val info = header.findViewById<LinearLayout>(R.id.playback_info)
    private val card = info.findViewById<View>(R.id.videodetail_description_container)
    private val description = info.findViewById<TextView>(R.id.videodetail_description)
    private val descriptionLines = description.maxLines
    private var previewLines = descriptionLines
    private val tabs = header.findViewById<View>(R.id.layout_change_bottom_section)
    private val discussion = root.findViewById<View>(R.id.contentContainer)
    private val player = root.findViewById<FutoVideoPlayer>(R.id.videodetail_player)
    private val cast = root.findViewById<View>(R.id.videodetail_cast)
    private val frame = root.findViewById<View>(R.id.layout_player_container)
    private val videoInset = (discussion.layoutParams as Constraints).topMargin
    private val toggle: View
    private var theaterChoice: Boolean? = null

    init {
        visibility = GONE
        isVerticalScrollBarEnabled = false
        clipToPadding = false
        setPadding(0, 0, 0, 16.dp(resources))
        root.addView(this, Constraints(0, 0).apply {
            leftToLeft = PARENT_ID
            rightToLeft = discussion.id
            topToBottom = frame.id
            topMargin = videoInset
            bottomToBottom = PARENT_ID
        })
        for (id in intArrayOf(R.id.layout_resume, R.id.layout_skip)) {
            root.findViewById<View>(id).updateLayoutParams<Constraints> { rightToRight = frame.id }
        }

        val controls = player.findViewById<View>(R.id.video_player_controller)
        val chapter = controls.findViewById<View>(R.id.text_chapter_current)
        val row = chapter.parent as ConstraintLayout
        toggle = LayoutInflater.from(context).inflate(R.layout.button_theater_v2, row, false)
        row.addView(toggle)
        chapter.updateLayoutParams<Constraints> { rightToLeft = toggle.id }
        toggle.setOnClickListener {
            theaterChoice = !toggle.isSelected
            updateLayout()
        }
        updateLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (info.parent !== this || !card.isVisible || MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.EXACTLY) return

        // Reserve the card footer, but let Up next and other content below the card scroll.
        var space = measuredHeight - paddingBottom - info.paddingTop - (card.measuredHeight - description.measuredHeight)
        for (i in 0 until info.indexOfChild(card)) {
            val row = info.getChildAt(i)
            if (row.visibility != GONE) space -= row.marginTop + row.measuredHeight + row.marginBottom
        }
        // Android adds line spacing between lines, but not after the last one.
        val lines = ((space + description.lineSpacingExtra) / description.lineHeight).toInt().coerceIn(1, previewLines)
        if (description.maxLines != lines) {
            description.maxLines = lines
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

    fun updateLayout() {
        val config = resources.configuration
        val width = config.screenWidthDp
        val split = MobileGridV2.supportsPanes(config) && tabs.isVisible && !cast.isVisible
        // A portrait tablet has room for the full-width video above both columns.
        // Keep the side-by-side default on squarer displays until the viewer chooses a mode.
        val tall = config.screenHeightDp >= width * 1.25f
        val theater = theaterChoice ?: tall
        toggle.isSelected = theater
        val right = if (theater) width / 2 else (width * 2 / 5).coerceIn(340, 480)
        // Only move the details when crossing between one and two columns. The video and the
        // discussion list stay attached, including when switching between the two wide layouts.
        if (split != (info.parent === this)) {
            if (split) {
                header.removeView(info)
                addView(info)
            } else {
                removeView(info)
                header.addView(info, 0)
                description.maxLines = descriptionLines
            }
        }
        previewLines = if (theater && !tall) 7 else 16

        val expanded = split && discussion.isVisible && player.layoutParams.height == WRAP_CONTENT
        toggle.isVisible = expanded
        if (!expanded && !isVisible) return
        isVisible = expanded
        val sideBySide = expanded && !theater
        val videoWidth = if (sideBySide) width - right else width
        // Only reserve space for the preview and read-more action when there is a description.
        val detailsHeight = if (card.isVisible) 304 else 240
        val maxHeight = minOf(config.screenHeightDp * 2 / 3, config.screenHeightDp - detailsHeight)
        player.inlineBoundsDp = if (expanded) Size(videoWidth, maxHeight) else null

        frame.updateLayoutParams<Constraints> {
            this.width = if (sideBySide) 0 else MATCH_PARENT
            rightToLeft = if (sideBySide) discussion.id else UNSET
            rightToRight = if (sideBySide) UNSET else PARENT_ID
        }
        discussion.updateLayoutParams<Constraints> {
            this.width = if (expanded) right.dp(resources) else MATCH_PARENT
            leftToLeft = if (expanded) UNSET else PARENT_ID
            topToBottom = if (sideBySide) UNSET else frame.id
            topToTop = if (sideBySide) PARENT_ID else UNSET
            topMargin = if (sideBySide || !discussion.isVisible) 0 else videoInset
        }
        toggle.contentDescription = context.getString(if (theater) R.string.v2_exit_theater else R.string.v2_enter_theater)
        TooltipCompat.setTooltipText(toggle, toggle.contentDescription)
    }
}
