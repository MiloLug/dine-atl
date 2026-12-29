// SPDX-License-Identifier: MIT
package dev.dine.hangs;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Button;
import android.widget.PopupMenu;

public class MenuActivity extends Activity {
	private Button anchor;

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		anchor = new Button(this);
		anchor.setText("anchor");
		setContentView(anchor);
	}

	@Override
	public void onWindowFocusChanged(boolean focused) {
		super.onWindowFocusChanged(focused);
		if (!focused || anchor == null)
			return;
		PopupMenu menu = new PopupMenu(this, anchor);
		menu.getMenu().add("Copy");
		menu.setOnMenuItemClickListener(item -> {
			Hang.here("a menu item");
			return true;
		});
		menu.show();
		anchor = null;
		Hang.log("ready");
	}
}
