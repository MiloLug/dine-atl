// SPDX-License-Identifier: MIT
package dev.dine.crashesreport;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Reports an exception as this app's failure; the report's lines follow, each with "report ". */
public class ReportActivity extends Activity {
	private boolean ran;

	@Override
	public void onWindowFocusChanged(boolean hasFocus) {
		if (!hasFocus || ran)
			return;
		ran = true;
		run();
		finish();
	}

	void run() {
		ATLTestHooks.reportFailure(new IllegalStateException("reported"));
		logReport();
	}

	static void logReport() {
		String path = ATLTestHooks.lastFailureReport();
		if (path == null) {
			Log.i("failures", "report none");
			return;
		}
		Log.i("failures", "report file " + new File(path).getName());
		try {
			for (String line : new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8).split("\n"))
				Log.i("failures", "report " + line);
		} catch (IOException e) {
			Log.i("failures", "report unreadable: " + e);
		}
	}
}
