package com.futo.platformplayer.views.mobile

import android.content.Context
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import com.futo.platformplayer.R
import com.futo.platformplayer.Settings
import com.futo.platformplayer.logging.Logger
import com.futo.platformplayer.states.StateApp
import com.google.android.material.color.MaterialColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsHeaderV2(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private enum class Status(val label: Int, val icon: Int) {
        AUTO(R.string.settings_autosave, R.drawable.ic_settings_save_v2),
        SAVING(R.string.settings_saving, R.drawable.ic_settings_save_v2),
        SAVED(R.string.settings_saved, R.drawable.ic_settings_saved_v2),
        FAILED(R.string.settings_save_failed, R.drawable.ic_refresh)
    }

    private lateinit var _button: ImageButton;
    private lateinit var _progress: View;
    private lateinit var _label: TextView;
    private lateinit var _advanced: LinearLayout;
    private var _confirmAfter = 0L;
    private val _confirm = Runnable { showStatus(Status.SAVED) }
    private var _saveAgain = false;
    private var _retryOnFailure = false;

    private var _status = Status.AUTO
        set(value) {
            field = if(value == Status.SAVED && !isAttachedToWindow) Status.AUTO else value;
            removeCallbacks(_confirm);
            // Keep fast writes visible without delaying the next save.
            if(field == Status.SAVED)
                postDelayed(_confirm, (_confirmAfter - SystemClock.uptimeMillis()).coerceAtLeast(0));
            else
                showStatus(field);
        }

    override fun onFinishInflate() {
        super.onFinishInflate();
        _button = findViewById(R.id.settings_save);
        _progress = findViewById(R.id.settings_save_progress);
        _label = findViewById(R.id.settings_save_status);
        _advanced = findViewById(R.id.settings_advanced);
        _button.setOnClickListener { save() };
        _status = Status.AUTO;
    }

    override fun onDetachedFromWindow() {
        if(_status == Status.SAVED)
            _status = Status.AUTO;
        super.onDetachedFromWindow();
    }

    fun setAdvancedField(field: View?) {
        _advanced.removeAllViews();
        _advanced.isVisible = field != null;
        if(field != null)
            _advanced.addView(field, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
    }

    fun flush() {
        when(_status) {
            Status.SAVING -> _retryOnFailure = true;
            Status.FAILED -> save();
            Status.AUTO, Status.SAVED -> Unit
        }
    }

    fun save() {
        if(_status == Status.SAVING) {
            _saveAgain = true;
            return;
        }

        _status = Status.SAVING;
        StateApp.instance.scope.launch(Dispatchers.IO) {
            val success = try {
                val settings = Settings.instance;
                checkNotNull(settings.getUnderlyingFile());
                settings.saveBlocking();
                true
            } catch(e: Exception) {
                Logger.e("Settings", "Could not save settings", e);
                false
            }

            withContext(Dispatchers.Main) {
                // A later edit may have arrived after the current write took its snapshot.
                val repeat = _saveAgain || (!success && _retryOnFailure);
                _saveAgain = false;
                _retryOnFailure = false;
                _status = if(success) Status.SAVED else Status.FAILED;
                if(repeat)
                    save();
            }
        }
    }

    private fun showStatus(status: Status) {
        _label.setText(status.label);
        _button.setImageResource(status.icon);
        _button.contentDescription = context.getString(if(status == Status.FAILED) R.string.settings_save_retry else R.string.save);
        if(status == Status.SAVING || status == Status.FAILED)
            _button.setColorFilter(MaterialColors.getColor(_button, R.attr.v2Accent));
        else
            _button.clearColorFilter();

        _progress.isVisible = status == Status.SAVING;
        if(status == Status.SAVING)
            _confirmAfter = SystemClock.uptimeMillis() + 500;
    }
}
