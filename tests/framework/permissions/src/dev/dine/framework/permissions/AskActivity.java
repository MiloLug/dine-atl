// SPDX-License-Identifier: MIT
package dev.dine.framework.permissions;

import android.app.Activity;
import android.app.Fragment;
import android.os.Looper;
import java.util.Arrays;
import java.util.concurrent.LinkedBlockingQueue;

public class AskActivity extends Activity {
	// "<code> <permissions> <results>", " off main" when it came on another thread
	static String result(int code, String[] permissions, int[] results) {
		return code + " " + Arrays.toString(permissions) + " " + Arrays.toString(results) +
		    (Looper.myLooper() == Looper.getMainLooper() ? "" : " off main");
	}

	final LinkedBlockingQueue<String> results = new LinkedBlockingQueue<>();

	@Override
	public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
		results.add(result(requestCode, permissions, grantResults));
	}

	public static class AskFragment extends Fragment {
		final LinkedBlockingQueue<String> results = new LinkedBlockingQueue<>();

		@Override
		public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
			results.add(result(requestCode, permissions, grantResults));
		}
	}
}
