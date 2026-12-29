// SPDX-License-Identifier: MIT
package dev.dine.keyboard;

import android.os.Bundle;
import android.view.ViewGroup;

// no soft input mode in its manifest entry; the buttons above the field change it
public class ModesActivity extends KeyboardActivity {
	public ModesActivity() {
		super("modes", BOTTOM);
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		ViewGroup column = (ViewGroup)((ViewGroup)findViewById(android.R.id.content)).getChildAt(0);
		column.addView(new ModeButtons(this, getWindow()), 1);
	}
}
