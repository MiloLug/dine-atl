// SPDX-License-Identifier: MIT
package dev.dine.appcode.helpers;

import android.app.Activity;
import android.os.Bundle;
import android.widget.FrameLayout;

// a window for the views whose haptic feedback the tests ask for: only an attached view gives it
public class HapticActivity extends Activity {
	public FrameLayout root;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		root = new FrameLayout(this);
		setContentView(root);
	}
}
