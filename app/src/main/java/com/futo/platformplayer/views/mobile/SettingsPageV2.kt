package com.futo.platformplayer.views.mobile

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.children
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePaddingRelative
import androidx.core.widget.doAfterTextChanged
import com.futo.platformplayer.R
import com.futo.platformplayer.dp
import com.futo.platformplayer.views.fields.FieldForm
import com.futo.platformplayer.views.fields.GroupField
import com.futo.platformplayer.views.fields.IField
import com.futo.platformplayer.views.fields.SettingsActions
import com.futo.platformplayer.views.fields.SettingsTopic
import com.futo.platformplayer.views.fields.Topic
import kotlin.math.ceil

class SettingsPageV2(context: Context, attrs: AttributeSet) : ConstraintLayout(context, attrs) {
    init { inflate(context, R.layout.view_settings_page_v2, this) }

    private val _back = findViewById<View>(R.id.button_back);
    private val _body = findViewById<View>(R.id.settings_body);
    private val _search = findViewById<EditText>(R.id.edit_search);
    private val _clear = findViewById<ImageButton>(R.id.button_clear_search);
    private val _tabs = findViewById<LinearLayout>(R.id.settings_tabs);
    private val _tabScroll = findViewById<HorizontalScrollView>(R.id.settings_tab_scroll);
    private val _index = findViewById<LinearLayout>(R.id.settings_index);
    private val _indexButton = findViewById<ImageButton>(R.id.settings_index_button);
    private val _indexScroll = findViewById<ScrollView>(R.id.settings_index_scroll);
    private val _scroll = findViewById<ScrollView>(R.id.v2_page_scroll);
    private val _separator = findViewById<View>(R.id.settings_separator);
    private val _matches = findViewById<View>(R.id.settings_advanced_matches);
    private val _matchLabel = _matches.findViewById<TextView>(R.id.settings_label);
    private val _empty = findViewById<View>(R.id.settings_empty);
    private val _dev = findViewById<View>(R.id.dev_settings);
    private val _container = findViewById<LinearLayout>(R.id.field_form_container);
    private val _whitespace = Regex("\\s+");
    private val _positions = mutableMapOf<Topic, Int>();
    private val _sections = mutableListOf<Section>();
    private var _tabWidth = 0;
    private var _topic = Topic.entries.first();
    private var _developerMode = false;
    private var _split = false;
    private var _showIndex = false;
    private var _query = "";
    private var _active: Section? = null;
    private var _advanced: IField? = null;

    val form = findViewById<FieldForm>(R.id.settings_form);
    val header = findViewById<SettingsHeaderV2>(R.id.settings_header);

    private val IField.settingsTopic get() = (this as View).getTag(R.id.settings_topic) as? SettingsTopic;

    init {
        _clear.setOnClickListener { clearSearch() };
        _indexButton.setOnClickListener {
            dismissKeyboard();
            _showIndex = !_showIndex;
            updatePanes();
        };
        _search.doAfterTextChanged {
            rememberPosition();
            _query = it.toString();
            _showIndex = false;
            filter();
            restorePosition();
        };
        _matches.minimumHeight = 48.dp(resources);
        _matches.setBackgroundResource(R.drawable.v2_panel);
        _matches.findViewById<ImageView>(R.id.settings_icon).setImageResource(R.drawable.ic_tune_300);
        _matchLabel.textSize = 13f;
        _matches.setOnClickListener { _advanced?.setValue(true) };
        form.onChanged.subscribe { field, _ ->
            if(field === _advanced)
                filter();
        };
        _scroll.setOnScrollChangeListener { _, _, _, _, _ -> updateHighlight(scrolled = true) };
        createTabs();
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec);
        val split = width >= 700.dp(resources);
        if(split != _split) {
            _split = split;
            _showIndex = false;
            updatePanes();
        }
        val available = width - _body.paddingLeft - _body.paddingRight - _tabs.paddingLeft - _tabs.paddingRight;
        val tabWidth = if(_tabWidth * _tabs.children.count { it.isVisible } <= available) _tabWidth else ViewGroup.LayoutParams.WRAP_CONTENT;
        if(_tabs.getChildAt(0).layoutParams.width != tabWidth)
            _tabs.children.forEach { it.updateLayoutParams { this.width = tabWidth } };
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    class TopicState(val topic: Topic, val positions: Map<Topic, Int>)

    fun saveTopic(): TopicState {
        rememberPosition();
        return TopicState(_topic, _positions.toMap());
    }

    fun restoreTopic(state: TopicState) {
        _positions.putAll(state.positions);
        _topic = state.topic;
        updateTabs(false);
        if(_body.isVisible) {
            updateMoreTab();
            restorePosition();
        }
    }

    fun setAtRoot(root: Boolean) {
        _back.isVisible = !root;
        header.updatePaddingRelative(start = if(root) resources.getDimensionPixelSize(R.dimen.v2_gutter) else 0);
    }

    fun setSearchQuery(query: String) {
        _search.setText(query);
    }

    fun setDeveloperMode(enabled: Boolean) {
        _developerMode = enabled;
        updateMoreTab();
    }

    fun startLoading() {
        rememberPosition();
        _body.isVisible = false;
        header.setAdvancedField(null);
    }

    fun displayFields() {
        _index.removeAllViews();
        _container.removeAllViews();
        _sections.clear();
        _active = null;
        _advanced = form.findField("advancedSettings");
        header.setAdvancedField(_advanced as? View);

        val topics = form.fields.filter { it !== _advanced }.groupBy { it.settingsTopic?.topic ?: Topic.MORE };
        for(topic in Topic.entries) {
            val fields = topics[topic].orEmpty();
            val standalone = fields.filterNot { it is GroupField }.groupBy { it.settingsTopic?.actions ?: SettingsActions.DEFAULT };
            for(actions in SettingsActions.entries) {
                val layoutPicker = topic == Topic.APP && actions == SettingsActions.DEFAULT;
                val rows = standalone[actions].orEmpty();
                if(rows.isEmpty() && !layoutPicker)
                    continue;
                val group = GroupField(context, context.getString(actions.title ?: topic.actionsTitle), context.getString(actions.description ?: topic.description)).withFields(rows);
                if(layoutPicker)
                    MobileUiV2.addLayoutSetting(form, group.findViewById(R.id.field_group_container));
                addSection(topic, group, actions.icon ?: topic.icon);
            }
            for(group in fields.filterIsInstance<GroupField>())
                addSection(topic, group);
        }
        _body.isVisible = true;
        updateMoreTab();
        restorePosition();
    }

    fun onBackPressed(): Boolean {
        if(_search.text.isNotEmpty())
            clearSearch();
        else if(_showIndex) {
            _showIndex = false;
            updatePanes();
        } else
            return false;
        return true;
    }

    private fun updateMoreTab() {
        val show = _developerMode || _sections.any { it.topic == Topic.MORE };
        _tabs.getChildAt(Topic.MORE.ordinal).isVisible = show;
        if(!show && _topic == Topic.MORE)
            selectTopic(Topic.APP);
        else
            filter();
    }

    private fun addSection(topic: Topic, group: GroupField, icon: Int = topic.icon) {
        val shortcut = LayoutInflater.from(context).inflate(R.layout.item_settings_index_v2, _index, false);
        val section = Section(topic, group, shortcut, icon);
        shortcut.setOnClickListener {
            _showIndex = false;
            updatePanes();
            _scroll.doOnLayout {
                _scroll.scrollTo(0, group.top);
                if(_scroll.scrollY == 0 && !_scroll.canScrollVertically(1))
                    highlight(section);
                else
                    updateHighlight();
                section.title.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_FOCUSED);
            }
        };
        _index.addView(shortcut);
        _container.addView(group, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        _sections.add(section);
    }

    private fun createTabs() {
        val inflater = LayoutInflater.from(context);
        for(item in Topic.entries) {
            val tab = inflater.inflate(R.layout.item_settings_tab_v2, _tabs, false) as TextView;
            tab.setText(item.title);
            tab.contentDescription = context.getString(item.title) + ". " + context.getString(item.description);
            tab.isSelected = item == _topic;
            tab.setOnClickListener { selectTopic(item) };
            _tabs.addView(tab);
            val labelWidth = ceil(tab.paint.measureText(tab.text.toString())).toInt();
            _tabWidth = maxOf(_tabWidth, labelWidth + tab.paddingLeft + tab.paddingRight);
        }
    }

    private fun selectTopic(item: Topic) {
        if(item == _topic)
            return;
        dismissKeyboard();
        header.flush();
        rememberPosition();
        _topic = item;
        updateTabs(true);
        _indexScroll.scrollTo(0, 0);
        filter();
        restorePosition();
    }

    private fun updateTabs(animate: Boolean) {
        _tabs.children.forEachIndexed { index, tab -> tab.isSelected = index == _topic.ordinal };
        _tabScroll.doOnLayout {
            val tab = _tabs.getChildAt(_topic.ordinal);
            val x = tab.left - (_tabScroll.width - tab.width) / 2;
            if(animate)
                _tabScroll.smoothScrollTo(x, 0);
            else
                _tabScroll.scrollTo(x, 0);
        }
    }

    private fun filter() {
        val terms = _query.lowercase().split(_whitespace).filter { it.isNotEmpty() };
        val advanced = _advanced?.value == true;
        var hidden = 0;
        for(section in _sections) {
            val show = terms.isNotEmpty() || section.topic == _topic;
            var visible = false;
            var showSubtitle = false;
            if(show) {
                for((row, keywords) in section.rows) {
                    val match = terms.all { keywords.contains(it) || section.subtitle.text.contains(it, ignoreCase = true) };
                    val hide = !advanced && (row as? IField)?.isAdvanced == true;
                    if(terms.isNotEmpty() && match && hide)
                        hidden++;
                    row.isVisible = match && !hide;
                    visible = visible || row.isVisible;
                    if(row.isVisible && terms.any { !keywords.contains(it) })
                        showSubtitle = true;
                }
            }
            section.group.isVisible = visible;
            section.subtitle.isVisible = showSubtitle;
            section.shortcut.isVisible = visible && terms.isEmpty();
            section.breadcrumb.isVisible = terms.isNotEmpty();
        }
        _matches.isVisible = hidden > 0;
        if(hidden > 0)
            _matchLabel.text = resources.getQuantityString(R.plurals.settings_advanced_matches, hidden, hidden);
        _clear.isVisible = _query.isNotEmpty();
        _dev.isVisible = _developerMode && _topic == Topic.MORE && terms.isEmpty();
        _empty.isVisible = !_dev.isVisible && hidden == 0 && _sections.none { it.group.isVisible };
        updatePanes();
    }

    private fun updatePanes() {
        val searching = _query.isNotBlank();
        val hasGroups = _sections.any { it.shortcut.isVisible };
        val sideBySide = _split && hasGroups;
        if(!hasGroups)
            _showIndex = false;
        _tabScroll.isVisible = !searching;
        _indexButton.isVisible = !_split && hasGroups;
        _indexButton.isSelected = _showIndex;
        _indexButton.setImageResource(if(_showIndex) R.drawable.ic_close_thin else R.drawable.ic_list);
        _indexButton.contentDescription = context.getString(if(_showIndex) R.string.settings_hide_groups else R.string.settings_show_groups);
        _indexScroll.isVisible = sideBySide || _showIndex;
        _scroll.isVisible = !_showIndex;
        _separator.isVisible = sideBySide;
        for(section in _sections) {
            section.icon.isVisible = !sideBySide;
            section.next.isVisible = !sideBySide;
        }
        _scroll.doOnLayout { updateHighlight() };
    }

    private fun rememberPosition() {
        if(_query.isBlank() && _scroll.isVisible)
            _positions[_topic] = _scroll.scrollY;
    }

    private fun restorePosition() {
        val y = if(_query.isBlank()) _positions[_topic] ?: 0 else 0;
        _scroll.doOnLayout { _scroll.scrollTo(0, y) };
    }

    private fun updateHighlight(scrolled: Boolean = false) {
        if(_query.isNotBlank())
            return;
        val atEnd = _scroll.scrollY > 0 && !_scroll.canScrollVertically(1);
        val section = _sections.lastOrNull { it.group.isVisible && (atEnd || it.group.top <= _scroll.scrollY + 2) };
        if(atEnd && _split && (scrolled || section !== _active))
            _indexScroll.scrollTo(0, _index.bottom);
        highlight(section);
    }

    private fun highlight(section: Section?) {
        if(_active === section)
            return;
        _active?.shortcut?.isSelected = false;
        _active = section;
        section?.shortcut?.isSelected = true;
    }

    private fun clearSearch() {
        setSearchQuery("");
        dismissKeyboard();
    }

    private fun dismissKeyboard() {
        if(_search.hasFocus()) {
            requestFocus();
            context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(windowToken, 0);
        }
    }

    private class Section(val topic: Topic, val group: GroupField, val shortcut: View, defaultIcon: Int) {
        val title = group.findViewById<TextView>(R.id.field_group_title);
        val subtitle = group.findViewById<TextView>(R.id.field_group_subtitle);
        val icon = group.findViewById<ImageView>(R.id.settings_icon);
        val breadcrumb = group.findViewById<TextView>(R.id.settings_breadcrumb).apply { setText(topic.title) };
        val next = shortcut.findViewById<ImageView>(R.id.settings_next);
        val rows = group.findViewById<LinearLayout>(R.id.field_group_container).children.associateWith {
            val text = (it as? IField)?.searchContent ?: with(it.resources) {
                listOf(R.string.mobile_layout_v2, R.string.mobile_layout_v2_description,
                    R.string.settings_next_layout_v2, R.string.settings_next_layout_classic).joinToString(" ") { getString(it) }
            }
            "${breadcrumb.text} ${title.text} $text".lowercase()
        };

        init {
            val image = group.descriptor?.icon?.takeIf { it != 0 } ?: defaultIcon;
            icon.setImageResource(image);
            shortcut.findViewById<ImageView>(R.id.settings_icon).setImageResource(image);
            shortcut.findViewById<TextView>(R.id.settings_label).text = title.text;
            shortcut.findViewById<TextView>(R.id.settings_summary).apply {
                text = subtitle.text;
                isVisible = text.isNotBlank();
            };
            subtitle.isVisible = false;
            next.rotation = if(group.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) 90f else -90f;
        }
    }
}
