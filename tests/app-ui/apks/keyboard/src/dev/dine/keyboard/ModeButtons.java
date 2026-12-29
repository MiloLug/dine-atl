// SPDX-License-Identifier: MIT
package dev.dine.keyboard;

import android.content.Context;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;

// "container" shows a scroll container, for which an unspecified mode resizes
class ModeButtons extends LinearLayout {
	private final Window window;

	ModeButtons(Context context, Window window) {
		super(context);
		this.window = window;
		add("resize", WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
		add("pan", WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
		add("nothing", WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
		add("state", WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED);
		add("attributes", new OnClickListener() {
			public void onClick(View view) {
				WindowManager.LayoutParams params = ModeButtons.this.window.getAttributes();
				params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN;
				ModeButtons.this.window.setAttributes(params);
			}
		});
		final ScrollView container = new ScrollView(context);
		container.setVisibility(INVISIBLE);
		addView(container, new LayoutParams(1, 1));
		add("container", new OnClickListener() {
			public void onClick(View view) {
				container.setVisibility(VISIBLE);
			}
		});
	}

	private void add(String text, final int mode) {
		add(text, new OnClickListener() {
			public void onClick(View view) {
				window.setSoftInputMode(mode);
			}
		});
	}

	private void add(String text, OnClickListener listener) {
		Button button = new Button(getContext());
		button.setText(text);
		button.setOnClickListener(listener);
		addView(button);
	}
}
