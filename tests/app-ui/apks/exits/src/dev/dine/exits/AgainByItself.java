// SPDX-License-Identifier: MIT
package dev.dine.exits;

import android.os.Bundle;
import android.os.Handler;
import java.util.Arrays;

/* The first run does what the buttons of these names do, half a second apart; each later one lets the thread go that the first
 * one left, and exits with 0. */
public abstract class AgainByItself extends AgainActivity {
	private static final int APART_MS = 500; // for a thread to get into its read
	private final String[] labels;

	AgainByItself(String... labels) {
		this.labels = labels;
	}

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		boolean first = Traces.runs(this) == 1;
		String[] does = first ? labels : Arrays.asList(labels).contains("native read") ? new String[] {"unblock"} : new String[0];
		Handler handler = new Handler();
		for (int i = 0; i < does.length; i++) {
			String label = does[i];
			handler.postDelayed(() -> does(label), (i + 1) * APART_MS);
		}
		if (!first)
			handler.postDelayed(() -> exit(0), (does.length + 1) * APART_MS);
	}

	public static class Exited extends AgainByItself {
		public Exited() {
			super("leave traces", "exit");
		}
	}

	public static class Killed extends AgainByItself {
		public Killed() {
			super("leave traces", "kill");
		}
	}

	public static class Closed extends AgainByItself {
		public Closed() {
			super("leave traces", "leave alert");
		}
	}

	public static class Crashed extends AgainByItself {
		public Crashed() {
			super("leave traces", "crash");
		}
	}

	public static class OwnHandler extends AgainByItself {
		public OwnHandler() {
			super("leave traces", "handler");
		}
	}

	public static class LeftOver extends AgainByItself {
		public LeftOver() {
			super("native read", "exit");
		}
	}

	public static class LeftOverOpen extends AgainByItself {
		public LeftOverOpen() {
			super("leave traces", "native read", "exit");
		}
	}
}
