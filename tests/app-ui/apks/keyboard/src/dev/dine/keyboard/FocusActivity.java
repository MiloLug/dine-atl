// SPDX-License-Identifier: MIT
package dev.dine.keyboard;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;

/* Fields at the top of the screen: "name" and "notes" open the keyboard, "calc", a keypad's display, takes the focus
 * without one. "swap" moves the focus from name to notes and back at once, "hide" asks the keyboard away. Logs the
 * focus and the keyboard's height in px: "focus <field> <gained>", "focus ime <px>". */
public class FocusActivity extends Activity {
	private static final String TAG = "keyboard";

	private EditText field(LinearLayout column, final String name) {
		EditText field = new EditText(this);
		field.setHint(name);
		field.setSingleLine();
		field.setOnFocusChangeListener(new View.OnFocusChangeListener() {
			public void onFocusChange(View v, boolean hasFocus) {
				Log.i(TAG, "focus " + name + " " + hasFocus);
			}
		});
		column.addView(field);
		return field;
	}

	private void button(LinearLayout column, String text, View.OnClickListener listener) {
		Button button = new Button(this);
		button.setText(text);
		button.setOnClickListener(listener);
		column.addView(button);
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		LinearLayout column = new LinearLayout(this);
		column.setOrientation(LinearLayout.VERTICAL);
		final EditText name = field(column, "name"), notes = field(column, "notes"), calc = field(column, "calc");
		calc.setShowSoftInputOnFocus(false);
		button(column, "swap", new View.OnClickListener() {
			public void onClick(View v) {
				notes.requestFocus();
				name.requestFocus();
			}
		});
		button(column, "hide", new View.OnClickListener() {
			public void onClick(View v) {
				InputMethodManager imm = (InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
				Log.i(TAG, "focus hide " + imm.hideSoftInputFromWindow(name.getWindowToken(), 0));
			}
		});
		column.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
			private int ime;

			public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
				int bottom = insets.getInsets(WindowInsets.Type.ime()).bottom;
				if (bottom != ime)
					Log.i(TAG, "focus ime " + bottom);
				ime = bottom;
				return insets;
			}
		});
		setContentView(column);
	}

	@Override
	protected void onResume() {
		super.onResume();
		Log.i(TAG, "focus shown");
	}
}
