package com.futo.platformplayer.views.sources

import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import com.futo.platformplayer.R
import com.futo.platformplayer.constructs.Event1
import com.futo.platformplayer.views.mobile.inflateMobileLayout
import com.futo.platformplayer.views.mobile.usesMobileV2
import com.futo.platformplayer.views.others.BulletPointView
import com.google.android.material.color.MaterialColors

class SourceInfoView : LinearLayout {
    val image: ImageView;
    val textTitle: TextView;
    val textDescription: TextView;
    val bulletPoints: LinearLayout;

    var onClick = Event1<Pair<String, Any>>();

    constructor(context: Context, attrs: AttributeSet? = null) : super(context, attrs) {
        inflateMobileLayout(R.layout.view_source_info, R.layout.view_source_info_v2);
        image = findViewById(R.id.icon);
        textTitle = findViewById(R.id.title);
        textDescription = findViewById(R.id.description);
        bulletPoints = findViewById(R.id.bullet_points);
        bulletPoints.removeAllViews();
    }

    constructor(context: Context, iconId: Int, title: String, description: String, points: List<String> = listOf(), isLinks: Boolean = false) : this(context) {
        image.setImageResource(iconId);
        textTitle.text = title;
        textDescription.text = description;
        if (context.usesMobileV2)
            textDescription.isVisible = description.isNotEmpty();

        val pointColor = if (isLinks) MaterialColors.getColor(this, R.attr.v2SourceLink, context.getColor(R.color.colorPrimary))
            else MaterialColors.getColor(this, R.attr.v2Text, Color.WHITE);
        for(point in points) {
            bulletPoints.addView(BulletPointView(context).withText(point).withTextColor(pointColor));
        }
    }

    fun withDescriptionColor(color: Int) : SourceInfoView {
        textDescription.setTextColor(color);
        if (context.usesMobileV2)
            image.setColorFilter(color);
        return this;
    }
}