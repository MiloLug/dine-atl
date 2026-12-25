// SPDX-License-Identifier: MIT
package dev.dine.framework.system;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;

// the app's focus for the clipboard's reads; its first focus reads the clipboard there
public class FocusActivity extends Activity {
	volatile boolean focused;
	volatile boolean readInFocus;
	volatile ClipData clipInFocus;

	@Override
	public void onWindowFocusChanged(boolean hasFocus) {
		super.onWindowFocusChanged(hasFocus);
		if (hasFocus && !readInFocus) {
			clipInFocus = ((ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE)).getPrimaryClip();
			readInFocus = true;
		}
		focused = hasFocus;
	}
}
