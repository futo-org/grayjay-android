package com.futo.platformplayer.views.fields

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.addTextChangedListener
import androidx.core.view.isVisible
import com.futo.platformplayer.R
import com.futo.platformplayer.constructs.Event3
import com.futo.platformplayer.views.mobile.inflateMobileLayout
import java.lang.reflect.Field

class StringField(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs), IField {
    private val title: TextView;
    private val description: TextView;
    private val input: EditText;
    private var lastValue = "";
    private var pattern: Regex? = null;
    private var invalidPattern = false;
    private val error: TextView;

    val validationWarning: String get() = error.text.toString();
    val isValid: Boolean get() = !invalidPattern && (pattern?.matches(value.toString()) ?: true);

    override var descriptor: FormField? = null;
    override var obj: Any? = null
        private set;
    override var field: Field? = null
        private set;
    override var reference: Any? = null;
    override var isAdvanced = false;
    override val value: Any get() = input.text.toString();
    override val searchContent: String get() = "${title.text} ${description.text}";
    override val onChanged = Event3<IField, Any, Any>();

    init {
        orientation = VERTICAL;
        inflateMobileLayout(R.layout.field_string, R.layout.field_string_v2);
        title = findViewById(R.id.field_title);
        description = findViewById(R.id.field_description);
        input = findViewById(R.id.field_input);
        error = findViewById(R.id.field_error);
        input.addTextChangedListener {
            val previous = lastValue;
            lastValue = it.toString();
            error.isVisible = lastValue.isNotEmpty() && !isValid;
            if (previous != lastValue) onChanged.emit(this, lastValue, previous);
        };
    }

    fun withValue(title: String, description: String?, value: String, regex: String? = null, regexWarning: String? = null): StringField {
        error.text = regexWarning?.takeIf { it.isNotBlank() } ?: context.getString(R.string.plugin_incorrect_format);
        invalidPattern = false;
        pattern = try { regex?.let { Regex(it) } } catch (_: IllegalArgumentException) { invalidPattern = true; null };
        this.title.text = title;
        this.description.text = description;
        this.description.visibility = if (description.isNullOrBlank()) View.GONE else View.VISIBLE;
        input.contentDescription = title;
        setValue(value);
        return this;
    }

    override fun fromField(obj: Any, field: Field, formField: FormField?, advanced: Boolean): StringField {
        this.obj = obj;
        this.field = field;
        descriptor = formField ?: field.getAnnotation(FormField::class.java);
        isAdvanced = advanced;
        return withValue(descriptor?.let { context.getString(it.title) } ?: field.name,
            descriptor?.subtitle?.takeIf { it != -1 }?.let { context.getString(it) },
            field.get(obj)?.toString().orEmpty());
    }

    override fun setField() {
        field?.set(obj, value);
    }

    override fun setValue(value: Any) {
        input.setText(value.toString());
    }
}
