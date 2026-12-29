package com.futo.platformplayer.views

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintLayout.GONE
import androidx.constraintlayout.widget.ConstraintLayout.inflate
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.futo.platformplayer.R
import com.futo.platformplayer.views.AnyAdapterView.Companion.asAny
import com.futo.platformplayer.views.adapters.AnyAdapter
import com.futo.platformplayer.views.adapters.AnyAdapter.AnyViewHolder
import com.futo.platformplayer.views.mobile.inflateMobileLayout
import com.futo.platformplayer.views.mobile.usesMobileV2
import com.google.android.material.imageview.ShapeableImageView

class LibrarySection: ConstraintLayout {
    val textName: TextView;
    val imageNavigate: ImageView;
    val recycler: RecyclerView;

    val noContent: NoResultsView;

    constructor(context: Context, attr: AttributeSet? = null) : super(context, attr) {
        inflateMobileLayout(R.layout.view_library_section, R.layout.view_library_section_v2);
        textName = findViewById(R.id.text_label)
        imageNavigate = findViewById(R.id.image_nav)
        recycler = findViewById(R.id.recycler_collection);
        noContent = findViewById(R.id.container_no_content);
    }

    fun setNavIcon(resId: Int) {
        imageNavigate.setImageResource(resId);
    }

    fun setContentEmptyMessage(icon: Int, msg: String) {

    }
    inline fun <T, reified V: AnyViewHolder<T>> getAnyAdapter(noinline onCreate: ((V)->Unit)? = null, orientation: Int = RecyclerView.HORIZONTAL): AnyAdapterView<T, V> {
        return recycler.asAny<T, V>(orientation, false, onCreate);
    }

    inline fun setSection(title: String, crossinline onOpen: (()->Unit)) {
        textName.text = title;
        if (context.usesMobileV2) imageNavigate.contentDescription = title
        imageNavigate.setOnClickListener { onOpen.invoke() };
    }

    fun setEmpty(title: String, txt: String, iconId: Int) {
        noContent.isVisible = true;
        recycler.isVisible = false;
        noContent.setText(title, txt, iconId);
    }
    fun clearEmpty() {
        noContent.isVisible = false;
        recycler.isVisible = true;
    }
}