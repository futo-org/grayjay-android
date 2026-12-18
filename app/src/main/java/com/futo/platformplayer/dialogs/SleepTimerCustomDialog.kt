package com.futo.platformplayer.dialogs

import android.app.AlertDialog
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.futo.platformplayer.R

/**
 * Lets the user enter a custom sleep timer duration as hours and minutes.
 */
class SleepTimerCustomDialog(context: Context, private val initialMinutes: Int?, private val onConfirm: (minutes: Int) -> Unit) : AlertDialog(context) {
    private lateinit var _editHours: EditText;
    private lateinit var _editMinutes: EditText;
    private lateinit var _textError: TextView;
    private lateinit var _buttonCancel: Button;
    private lateinit var _buttonConfirm: LinearLayout;

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState);
        setContentView(LayoutInflater.from(context).inflate(R.layout.dialog_sleep_timer_custom, null));

        _editHours = findViewById(R.id.edit_hours);
        _editMinutes = findViewById(R.id.edit_minutes);
        _textError = findViewById(R.id.text_error);
        _buttonCancel = findViewById(R.id.button_cancel);
        _buttonConfirm = findViewById(R.id.button_confirm);

        if (initialMinutes != null && initialMinutes > 0) {
            _editHours.setText((initialMinutes / 60).toString());
            _editMinutes.setText((initialMinutes % 60).toString());
        }

        _buttonCancel.setOnClickListener { dismiss(); };
        _buttonConfirm.setOnClickListener { confirm(); };
        _editMinutes.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                confirm();
                true;
            } else false;
        };
    }

    private fun confirm() {
        val hoursText = _editHours.text.toString().trim();
        val minutesText = _editMinutes.text.toString().trim();
        val hours = if (hoursText.isEmpty()) 0 else hoursText.toIntOrNull();
        val minutes = if (minutesText.isEmpty()) 0 else minutesText.toIntOrNull();

        if (hours == null || minutes == null || hours < 0 || hours > MAX_HOURS || minutes < 0 || minutes > 59) {
            showError(context.getString(R.string.sleep_timer_custom_invalid, MAX_HOURS));
            return;
        }

        val totalMinutes = hours * 60 + minutes;
        if (totalMinutes <= 0) {
            showError(context.getString(R.string.sleep_timer_custom_zero));
            return;
        }

        _textError.visibility = View.GONE;
        onConfirm(totalMinutes);
        dismiss();
    }

    private fun showError(text: String) {
        _textError.text = text;
        _textError.visibility = View.VISIBLE;
    }

    override fun show() {
        super.show();

        window?.apply {
            clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        };
        _editHours.requestFocus();
    }

    companion object {
        const val MAX_HOURS = 23;
    }
}
