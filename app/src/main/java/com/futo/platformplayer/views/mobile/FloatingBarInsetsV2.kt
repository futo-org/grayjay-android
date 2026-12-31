package com.futo.platformplayer.views.mobile

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import androidx.core.view.ancestors
import androidx.core.view.children
import androidx.core.view.updatePaddingRelative
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.futo.platformplayer.R
import com.futo.platformplayer.dp
import com.futo.platformplayer.fragment.mainactivity.main.HomeFragment
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.color.MaterialColors

object FloatingBarInsetsV2 : FragmentManager.FragmentLifecycleCallbacks() {
    private val pageAttachment = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) {
            val pager = view.ancestors.filterIsInstance<ViewPager2>().firstOrNull()
            val bottom = pager?.getTag(R.id.v2_pager_inset) as? Int ?: return
            applyTo(view, bottom)
        }

        override fun onViewDetachedFromWindow(view: View) = Unit
    }

    // Cached channel and artist tabs can be detached while the mini player opens or closes.
    override fun onFragmentViewCreated(fm: FragmentManager, f: Fragment, v: View, savedInstanceState: Bundle?) {
        if (f.parentFragment == null) return
        v.addOnAttachStateChangeListener(pageAttachment)
        if (v.isAttachedToWindow) pageAttachment.onViewAttachedToWindow(v)
    }

    // Fixed pages keep the inset on the outer container. Only the page's vertical list
    // should scroll through it, never a horizontal shelf, a dialog or a list inside a row.
    fun applyTo(content: View, bottom: Int): Boolean {
        val fixed = mutableListOf<View>()
        var footer: ViewGroup? = null
        var scroller: ViewGroup? = null

        fun visit(view: View) {
            if (view !is ViewGroup) return
            if (view is HomeFragment.HomeView) {
                view.findViewById<View>(R.id.v2_feed_viewport)?.applyHomeFade(bottom)
            }
            when (view.id) {
                R.id.overlay_container, R.id.overlay_create_playlist, R.id.overlay,
                R.id.replies_overlay, R.id.layout_scroll_to_top, R.id.empty_pager_container,
                R.id.layout_not_logged_in, R.id.layout_polycentric_disabled, R.id.no_results -> fixed.add(view)
                R.id.container_bottom -> footer = view
                R.id.settings_index_scroll -> view.applyScrollInset(bottom, null)
                R.id.v2_page_scroll -> scroller = view
                else -> when (view) {
                    is AppBarLayout -> return
                    is ViewPager2 -> if (view.orientation == ViewPager2.ORIENTATION_HORIZONTAL) scroller = view
                    is RecyclerView -> when (view.id) {
                        R.id.list_results, R.id.recycler_subscriptions, R.id.recycler_history,
                        R.id.list_downloaded, R.id.recycler_playlists, R.id.recycler_playlist,
                        R.id.video_list_editor, R.id.recycler, R.id.list_suggestions, R.id.list,
                        R.id.recycler_comments, R.id.recycler_videos, R.id.recycler_import,
                        R.id.container_notifications -> scroller = view
                    }
                    else -> view.children.forEach(::visit)
                }
            }
        }
        visit(content)
        val list = scroller ?: return false
        if (list is ViewPager2) {
            list.setTag(R.id.v2_pager_inset, bottom)
            list.children.filterIsInstance<RecyclerView>().forEach { pages ->
                pages.children.forEach { applyTo(it, bottom) }
            }
        } else {
            list.clipToPadding = false
            list.applyScrollInset(bottom, footer)
        }
        fixed.forEach { it.applyFixedInset(bottom) }
        return true
    }

    // Keep the fade below the last reachable row, even when the feed toolbar collapses.
    private fun View.applyHomeFade(bottom: Int) {
        // Keep the uncovered column readable down to the edge of a wide window.
        val height = if (NavigationBarV2.isWide(resources)) minOf(bottom, 16.dp(resources)) else bottom
        if ((foreground?.intrinsicHeight ?: 0) == height) return
        val color = MaterialColors.getColor(this, R.attr.v2Background)
        foreground = if (bottom == 0) null else GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(ColorUtils.setAlphaComponent(color, 0), color)
        ).apply { setSize(-1, height) }
    }

    private fun View.applyScrollInset(bottom: Int, footer: ViewGroup?) {
        val original = originalBottom(paddingBottom)
        val gap = if (bottom > 0) 6.dp(resources) else 0
        val padded = bottom + maxOf(gap, original)
        if (footer == null) {
            updatePaddingRelative(bottom = padded)
            return
        }

        // The Files feed adds and removes its Play All row as the folder changes.
        fun updateFooter() {
            val pinned = footer.childCount > 0
            footer.updatePaddingRelative(bottom = if (pinned) bottom else 0)
            updatePaddingRelative(bottom = if (pinned) original else padded)
        }
        footer.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
            override fun onChildViewAdded(parent: View, child: View) = updateFooter()
            override fun onChildViewRemoved(parent: View, child: View) = updateFooter()
        })
        updateFooter()
    }

    private fun View.applyFixedInset(bottom: Int) {
        when (id) {
            R.id.overlay_container, R.id.overlay_create_playlist, R.id.overlay -> return applySheetInset(bottom)
        }
        val params = layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val margin = originalBottom(params.bottomMargin) + bottom
        if (params.bottomMargin == margin) return
        params.bottomMargin = margin
        requestLayout()
    }

    // Keep the sheet above the bars while its dimmed, touch-blocking host covers the gaps around them.
    private fun View.applySheetInset(bottom: Int) {
        if (paddingBottom == bottom) return
        updatePaddingRelative(bottom = bottom)
        isClickable = true
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        foregroundGravity = Gravity.BOTTOM or Gravity.FILL_HORIZONTAL
        foreground = if (bottom == 0) null else GradientDrawable().apply {
            setColor(MaterialColors.getColor(this@applySheetInset, R.attr.v2Scrim))
            setSize(-1, bottom)
        }
    }

    private fun View.originalBottom(current: Int): Int =
        getTag(R.id.v2_original_bottom) as? Int ?: current.also { setTag(R.id.v2_original_bottom, it) }
}
