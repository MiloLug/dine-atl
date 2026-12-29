// SPDX-License-Identifier: MIT
package dev.dine.accounts;

import android.app.Activity;
import android.app.WallpaperManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.util.Log;

import java.security.KeyStore;

/* Asks the clipboard, the key store, the wallpaper and the push distributor once each, for the lines of the none backend and what
 * gtk's desktop has. */
public class MainActivity extends Activity {
	private static final String REGISTER = "org.unifiedpush.android.distributor.REGISTER", KEY = "dine-main";
	private boolean started;

	static void log(String line) {
		Log.i("system", "system: " + line);
	}

	@Override
	public void onWindowFocusChanged(boolean hasFocus) { // a read of the clipboard needs the focus
		super.onWindowFocusChanged(hasFocus);
		if (!hasFocus || started)
			return;
		started = true;
		ClipboardManager clipboard = (ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
		clipboard.getPrimaryClip();
		clipboard.getPrimaryClipDescription();
		clipboard.setPrimaryClip(ClipData.newPlainText("", "dine"));
		try {
			Keystore.generateAes(KEY);
			KeyStore store = Keystore.load();
			store.getKey(KEY, null);
			store.size();
			store.deleteEntry(KEY);
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
		WallpaperManager wallpaper = WallpaperManager.getInstance(this);
		log("wallpaper host allowed " + wallpaper.isSetWallpaperAllowed() + " supported " + wallpaper.isWallpaperSupported());
		int distributors = getPackageManager().queryBroadcastReceivers(new Intent(REGISTER), 0).size();
		log("push distributors " + distributors);
		if (distributors == 0) // the desktop's would keep the registration
			sendBroadcast(new Intent(REGISTER).putExtra("token", "dine").putExtra("application", getPackageName()));
		finish();
	}
}
