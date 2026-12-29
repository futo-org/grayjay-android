package com.futo.platformplayer.views.mobile

import android.content.Context
import android.util.AttributeSet
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintSet
import androidx.core.content.res.use
import androidx.core.view.children
import androidx.core.view.updateLayoutParams
import com.futo.platformplayer.R

class AdaptiveHeaderV2(context: Context, attrs: AttributeSet) : ConstraintLayout(context, attrs) {
    private val compact = ConstraintSet()
    private val wide = ConstraintSet()
    private val wideAt = context.obtainStyledAttributes(attrs, R.styleable.AdaptiveHeaderV2).use {
        wide.load(context, it.getResourceId(R.styleable.AdaptiveHeaderV2_wideConstraintsV2, 0))
        val width = it.getDimensionPixelSize(R.styleable.AdaptiveHeaderV2_wideAtV2, 0)
        if (it.getBoolean(R.styleable.AdaptiveHeaderV2_scaleForTextV2, false)) {
            (width * resources.configuration.fontScale.coerceAtLeast(1f)).toInt()
        } else width
    }
    private var isWide = false

    override fun onFinishInflate() {
        super.onFinishInflate()
        compact.clone(this)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val expanded = MeasureSpec.getSize(widthMeasureSpec) >= wideAt
        if (expanded != isWide) {
            isWide = expanded
            val constraints = if (isWide) wide else compact
            // MainActivity keeps views across rotations. Only move controls, retaining visibility, input and focus.
            for (child in children) {
                child.updateLayoutParams<LayoutParams> { constraints.applyToLayoutParams(child.id, this) }
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
