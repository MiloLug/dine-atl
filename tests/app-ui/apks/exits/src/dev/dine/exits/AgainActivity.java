// SPDX-License-Identifier: MIT
package dev.dine.exits;

import android.app.AlertDialog;
import android.atl.ATLTestHooks;
import android.os.Bundle;
import android.os.SystemClock;

/* The exits' buttons for an app that is started again: logs what it finds of the run before it. */
public class AgainActivity extends MainActivity {
	private interface Body {
		void run() throws Exception;
	}

	private static void checked(Body body) {
		try {
			body.run();
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		add("leave traces", () -> checked(() -> {
			Traces.leave(this);
			log("leaves traces");
		}));
		add("leave alert", () -> new AlertDialog.Builder(this).setTitle("Left open").show());
		add("end under a new alert", () -> getWindow().getDecorView().postDelayed(() -> { // time for the next request
			new AlertDialog.Builder(this).setTitle("Left open").show();
			getWindow().getDecorView().postDelayed(() -> exit(0), 50); // while the alert comes in
		}, 3000));
		add("hook four seconds", () -> {
			hook("hook", () -> SystemClock.sleep(4000));
			exit(3);
		});
		add("hold run", () -> {
			ATLTestHooks.shared.put("run", getApplication());
			finish();
		});
		add("unblock", ATLTestHooks::unblock);
		add("hold end", () -> {
			ATLTestHooks.holdEnd();
			exit(3);
		});
		add("crash held", () -> {
			ATLTestHooks.holdEnd();
			throw new IllegalStateException("with its end held");
		});
		checked(() -> {
			log("version " + getPackageManager().getPackageInfo(getPackageName(), 0).versionCode);
			log("again " + Traces.found(this));
		});
	}
}
