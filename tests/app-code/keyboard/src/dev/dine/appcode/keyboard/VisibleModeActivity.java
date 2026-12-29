// SPDX-License-Identifier: MIT
package dev.dine.appcode.keyboard;

import android.os.Bundle;
import android.widget.EditText;
import dev.dine.appcode.helpers.PlainActivity;

// its manifest entry says stateVisible; a field has the focus from the start
public class VisibleModeActivity extends PlainActivity {
	EditText field;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		field = new EditText(this);
		setContentView(field);
		field.requestFocus();
	}
}
