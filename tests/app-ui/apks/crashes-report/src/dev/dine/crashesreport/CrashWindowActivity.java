// SPDX-License-Identifier: MIT
package dev.dine.crashesreport;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import java.io.File;

/** Asks for the crash window; the app goes on until one of its buttons ends the process as a crash does. */
public class CrashWindowActivity extends Activity {
	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		LinearLayout layout = new LinearLayout(this);
		layout.setOrientation(LinearLayout.VERTICAL);
		addButton(layout, "Show", new Runnable() {
			public void run() {
				ATLTestHooks.reportFailure(new IllegalStateException("crash window"));
				Log.i("failures", "crash window started " + ATLTestHooks.showCrashWindow(ATLTestHooks.lastFailureReport()));
			}
		});
		addButton(layout, "Delete the report", new Runnable() {
			public void run() {
				Log.i("failures", "report deleted " + new File(ATLTestHooks.lastFailureReport()).delete());
			}
		});
		addButton(layout, "End", new Runnable() {
			public void run() {
				Runtime.getRuntime().halt(10);
			}
		});
		addButton(layout, "Hang at the end", new Runnable() {
			public void run() {
				hangAtTheEnd();
			}
		});
		setContentView(layout);
	}

	private void addButton(LinearLayout layout, String label, final Runnable action) {
		Button button = new Button(this);
		button.setText(label);
		button.setOnClickListener(new View.OnClickListener() {
			public void onClick(View view) {
				action.run();
			}
		});
		layout.addView(button);
	}

	private static void hangAtTheEnd() {
		Runtime.getRuntime().addShutdownHook(new Thread() {
			@Override
			public void run() {
				Log.i("failures", "hook runs");
				while (true) {
					try {
						Thread.sleep(1000);
					} catch (InterruptedException e) {
					}
				}
			}
		});
		System.exit(10);
	}
}
