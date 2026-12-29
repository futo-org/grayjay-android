package com.futo.platformplayer.fragment.mainactivity.main

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.Spinner
import android.widget.TextView
import androidx.core.widget.addTextChangedListener
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.futo.platformplayer.R
import com.futo.platformplayer.UISlideOverlays
import com.futo.platformplayer.stores.FragmentedStorage
import com.futo.platformplayer.stores.StringStorage
import com.futo.platformplayer.views.adapters.SubscriptionAdapter
import com.futo.platformplayer.views.mobile.MobileGridV2
import com.futo.platformplayer.views.mobile.inflateMobileLayout
import com.futo.platformplayer.views.mobile.mobileLayout
import com.futo.platformplayer.views.mobile.usesMobileV2

class CreatorsFragment : MainFragment() {
    override val isMainView : Boolean = true;
    override val hasBottomBar: Boolean get() = true;

    private var _spinnerSortBy: Spinner? = null;
    private var _overlayContainer: FrameLayout? = null;
    private var _containerSearch: FrameLayout? = null;
    private var _editSearch: EditText? = null;
    private var _textMeta: TextView? = null;
    private var _buttonClearSearch: ImageButton? = null
    private var _ordering = FragmentedStorage.get<StringStorage>("creators_ordering")


    override fun onCreateMainView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val view = inflater.inflateMobileLayout(
            R.layout.fragment_creators,
            R.layout.fragment_creators_v2,
            container, false
        );
        _containerSearch = view.findViewById(R.id.container_search);
        val editSearch: EditText = view.findViewById(R.id.edit_search);
        val buttonClearSearch: ImageButton = view.findViewById(R.id.button_clear_search)
        _editSearch = editSearch
        _textMeta = view.findViewById(R.id.text_meta);
        _buttonClearSearch = buttonClearSearch
        buttonClearSearch.setOnClickListener {
            editSearch.text.clear()
            editSearch.requestFocus()
            _buttonClearSearch?.visibility = View.INVISIBLE;
        }

        val adapter = SubscriptionAdapter(inflater, getString(R.string.confirm_delete_subscription), _ordering?.value?.toIntOrNull() ?: 5) { subs ->
            _textMeta?.let {
                it.text = "${subs.size} creator${if(subs.size > 1) "s" else ""}";
            }
        };
        adapter.onClick.subscribe { platformUser -> navigate<ChannelFragment>(platformUser) };
        adapter.onSettings.subscribe { sub -> _overlayContainer?.let { UISlideOverlays.showSubscriptionOptionsOverlay(sub, it) } }

        _overlayContainer = view.findViewById(R.id.overlay_container);
        val spinnerSortBy: Spinner = view.findViewById(R.id.spinner_sortby);
        spinnerSortBy.adapter = ArrayAdapter(
            view.context,
            inflater.context.mobileLayout(R.layout.spinner_item_simple, R.layout.spinner_item_simple_v2),
            resources.getStringArray(R.array.subscriptions_sortby_array)
        ).also {
            it.setDropDownViewResource(R.layout.spinner_dropdownitem_simple);
        };
        spinnerSortBy.setSelection(adapter.sortBy);
        spinnerSortBy.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>, view: View?, pos: Int, id: Long) {
                adapter.sortBy = pos;
                _ordering.setAndSave(pos.toString())
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        };

        _spinnerSortBy = spinnerSortBy;

        _editSearch?.addTextChangedListener {
            adapter.query = it.toString()
            if (it?.isEmpty() == true) {
                _buttonClearSearch?.visibility = View.INVISIBLE
            } else {
                _buttonClearSearch?.visibility = View.VISIBLE
            }
        }

        val recyclerView = view.findViewById<RecyclerView>(R.id.recycler_subscriptions);
        recyclerView.adapter = adapter;
        recyclerView.layoutManager = if (view.context.usesMobileV2) {
            MobileGridV2.directory(recyclerView)
        } else LinearLayoutManager(view.context)
        return view;
    }

    override fun onDestroyMainView() {
        super.onDestroyMainView();
        _spinnerSortBy = null;
        _overlayContainer = null;
        _editSearch = null;
        _containerSearch = null;
    }

    companion object {
        fun newInstance() = CreatorsFragment().apply {}
    }
}