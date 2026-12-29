// SPDX-License-Identifier: MIT
package dev.dine.sharing;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Handler;
import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;

/* A section's steps, each posted after the last; ends with the next section. Each start logs what
 * resolution answers for its intent; a start the host takes waits for the test shell's log. */
abstract class Section {
	private static final int WAIT_MS = 5000;

	final Activity activity;
	final Handler handler;
	private final String feature;
	private final Runnable next;
	final ArrayDeque<Runnable> steps = new ArrayDeque<>();
	private boolean took;

	Section(String feature, Activity activity, Handler handler, Runnable next) {
		this.feature = feature;
		this.activity = activity;
		this.handler = handler;
		this.next = next;
	}

	void log(String line) {
		MainActivity.log(feature + " " + line);
	}

	// what apps check before a start; each step's start shows it agrees
	String resolved(Intent intent) {
		ComponentName name = intent.resolveActivity(activity.getPackageManager());
		return name != null ? name.flattenToString() : "null";
	}

	// the host's calls with the app's dirs as <files> and <cache>, "|" between lines
	String hostCalls() throws IOException {
		String calls = ATLTestHooks.shellLog().trim();
		for (File dir : new File[] {activity.getFilesDir(), activity.getCacheDir()}) {
			String tag = dir.equals(activity.getFilesDir()) ? "<files>" : "<cache>";
			calls = calls.replace(dir.getCanonicalPath(), tag).replace(dir.getPath(), tag);
		}
		return calls.replace('\n', '|');
	}

	void start(String step, Intent intent, boolean waits) {
		log(step + " " + resolved(intent));
		try {
			activity.startActivity(intent);
		} catch (ActivityNotFoundException e) {
			log(step + "-start " + e.getClass().getSimpleName() + " " + e.getMessage());
			advance();
			return;
		}
		if (!waits)
			awaitHost(step, System.currentTimeMillis() + WAIT_MS);
	}

	// the host's call comes in the start's call, or posted after a copy
	private void awaitHost(String step, long end) {
		try {
			String calls = hostCalls();
			if (calls.isEmpty() && System.currentTimeMillis() < end) {
				handler.postDelayed(() -> awaitHost(step, end), 20);
				return;
			}
			log(step + "-host " + calls);
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
		advance();
	}

	// the test shell from here to the section's end
	void takeShell() {
		try {
			ATLTestHooks.takeShell();
		} catch (InterruptedException e) {
			throw new RuntimeException(e);
		}
		took = true;
	}

	void advance() {
		Runnable step = steps.poll();
		handler.post(step != null ? step : this::end);
	}

	void end() {
		if (took)
			ATLTestHooks.releaseShell();
		took = false;
		next.run();
	}

	abstract void run();
}
