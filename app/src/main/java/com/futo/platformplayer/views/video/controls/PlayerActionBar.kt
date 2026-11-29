package com.futo.platformplayer.views.video.controls

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import androidx.core.view.ViewCompat
import androidx.media3.common.util.UnstableApi
import com.futo.platformplayer.R
import com.futo.platformplayer.upscaler.PlayerUpscaler
import kotlin.math.ceil
import kotlin.math.min

@UnstableApi
class PlayerActionBar @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : ViewGroup(context, attrs) {
    private val toggleIds = listOf(R.id.button_upscale, R.id.button_loop, R.id.button_rotate_lock, R.id.button_autoplay)
    private val activeIds = mutableSetOf<Int>()
    private val unavailableIds = mutableSetOf<Int>()
    private val positions = mutableMapOf<View, RectF>()
    private val trayBounds = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var upscaler: PlayerUpscaler? = null
    private var ready = false

    var isExpanded = false
        private set
    var onInteraction: (() -> Unit)? = null

    init {
        setWillNotDraw(false)
        isClickable = true
        elevation = dp(8).toFloat()
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        findViewById<View>(R.id.button_player_actions_more).setOnClickListener {
            setExpanded(!isExpanded)
            onInteraction?.invoke()
        }
        ready = true
        updateDisclosure()
    }

    fun bind(upscaler: PlayerUpscaler) {
        this.upscaler?.onChanged?.remove(this)
        this.upscaler = upscaler
        if (isAttachedToWindow) subscribe()
        setActive(R.id.button_upscale, upscaler.isEnabled)
    }

    fun setActive(id: Int, active: Boolean) {
        val changed = if (active) activeIds.add(id) else activeIds.remove(id)
        if (id != R.id.button_upscale) {
            findViewById<View>(id)?.let {
                it.isSelected = active
                ViewCompat.setStateDescription(it, context.getString(
                    if (active) R.string.player_action_on else R.string.player_action_off))
            }
        }
        if (changed) {
            requestLayout()
            invalidate()
        }
    }

    fun setAvailable(id: Int, available: Boolean) {
        val changed = if (available) unavailableIds.remove(id) else unavailableIds.add(id)
        if (changed) requestLayout()
    }

    fun setExpanded(expanded: Boolean) {
        if (isExpanded == expanded) return
        isExpanded = expanded
        updateDisclosure()
        requestLayout()
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        subscribe()
    }

    override fun onDetachedFromWindow() {
        upscaler?.onChanged?.remove(this)
        setExpanded(false)
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (!isVisible) setExpanded(false)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val button = dp(50)
        val inset = dp(2)
        val gap = dp(2)
        val toggles = toggleIds.filter { it !in unavailableIds }
        val fixed = listOf(R.id.button_player_actions_more, R.id.button_cast, R.id.button_settings)
            .filter { it !in unavailableIds }
        val active = if (isExpanded) emptyList() else toggles.filter { it in activeIds }
        val desired = maxOf((fixed.size + active.size) * button,
            if (isExpanded) toggles.size * button + inset * 2 else 0)
        val width = resolveSize(desired, widthMeasureSpec)
        val capacity = (width / button).coerceAtLeast(fixed.size)
        val pinned = active.take(capacity - fixed.size)
        val primary = pinned + fixed
        val secondary = if (isExpanded) toggles else active.drop(pinned.size)
        val columns = ((width - inset * 2) / button).coerceAtLeast(1)
        val rows = ceil(secondary.size.toDouble() / columns).toInt()
        val height = button + if (rows > 0) gap + rows * button + inset * 2 else 0
        setMeasuredDimension(width, resolveSize(height, heightMeasureSpec))
        positions.clear()
        trayBounds.setEmpty()
        primary.forEachIndexed { index, id ->
            val left = width - (primary.size - index) * button
            place(findViewById(id), left, 0, button, button)
        }
        if (secondary.isNotEmpty()) {
            val top = button + gap
            trayBounds.set((width - min(columns, secondary.size) * button - inset * 2).toFloat(), top.toFloat(),
                width.toFloat(), height.toFloat())
            secondary.chunked(columns).forEachIndexed { row, ids ->
                ids.forEachIndexed { column, id ->
                    val left = width - inset - (ids.size - column) * button
                    val y = top + inset + row * button
                    place(findViewById(id), left, y, button, button)
                }
            }
        }
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            child.visibility = if (child in positions) VISIBLE else GONE
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        positions.forEach { (view, rect) ->
            view.layout(rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt())
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (isExpanded && !trayBounds.isEmpty) {
            paint.color = Color.argb(220, 24, 26, 30)
            canvas.drawRoundRect(trayBounds, dp(8).toFloat(), dp(8).toFloat(), paint)
        }
    }

    override fun generateDefaultLayoutParams() = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
    override fun generateLayoutParams(attrs: AttributeSet?) = LayoutParams(context, attrs)
    override fun generateLayoutParams(p: LayoutParams?) = LayoutParams(p)

    private fun subscribe() {
        upscaler?.let {
            it.onChanged.remove(this)
            it.onChanged.subscribe(this) { setActive(R.id.button_upscale, it.isEnabled) }
            setActive(R.id.button_upscale, it.isEnabled)
        }
    }

    private fun updateDisclosure() {
        if (!ready) return
        findViewById<ImageButton>(R.id.button_player_actions_more).apply {
            setImageResource(if (isExpanded) R.drawable.ic_player_actions_collapse else R.drawable.ic_more)
            contentDescription = context.getString(if (isExpanded) R.string.player_actions_less else R.string.player_actions_more)
            tooltipText = contentDescription
            ViewCompat.setStateDescription(this, context.getString(
                if (isExpanded) R.string.player_actions_expanded else R.string.player_actions_collapsed))
        }
    }

    private fun place(view: View, left: Int, top: Int, width: Int, height: Int) {
        view.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        positions[view] = RectF(left.toFloat(), top.toFloat(), (left + width).toFloat(), (top + height).toFloat())
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
}
