// SPDX-License-Identifier: MIT
package dev.dine.hangs;

import android.app.Activity;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.EditText;
import android.widget.LinearLayout;

public class TextActivity extends Activity {
	private EditText field(LinearLayout list, String hint) {
		EditText field = new EditText(this);
		field.setHint(hint);
		field.setSingleLine(true);
		list.addView(field, new LinearLayout.LayoutParams(200, 50));
		return field;
	}

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		LinearLayout list = new LinearLayout(this);
		list.setOrientation(LinearLayout.VERTICAL);
		field(list, "text").addTextChangedListener(new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence text, int start, int count, int after) {}

			@Override
			public void onTextChanged(CharSequence text, int start, int before, int count) {}

			@Override
			public void afterTextChanged(Editable text) {
				Hang.here("a text watcher");
			}
		});
		EditText acts = field(list, "action");
		acts.setOnFocusChangeListener((view, focused) -> {
			if (focused)
				Hang.log("field focused");
		});
		acts.setOnEditorActionListener((view, action, event) -> {
			Hang.here("an editor action");
			return true;
		});
		setContentView(list);
	}

	@Override
	protected void onPostResume() {
		super.onPostResume();
		Hang.log("ready");
	}
}
