// SPDX-License-Identifier: MIT
package dev.dine.exits;

import android.os.Handler;

/* The app does what the button of its name does, by itself. */
public abstract class ByItself extends MainActivity {
	private final String label;

	ByItself(String label) {
		this.label = label;
	}

	@Override
	protected void onPostResume() {
		super.onPostResume();
		new Handler().post(() -> does(label));
	}

	public static class Hooks extends ByItself {
		public Hooks() {
			super("hooks");
		}
	}

	public static class HookHangs extends ByItself {
		public HookHangs() {
			super("hook hangs");
		}
	}

	public static class Kill extends ByItself {
		public Kill() {
			super("kill");
		}
	}

	public static class Halt extends ByItself {
		public Halt() {
			super("halt");
		}
	}

	public static class ExitPool extends ByItself {
		public ExitPool() {
			super("exit pool");
		}
	}

	public static class AlertCrash extends ByItself {
		public AlertCrash() {
			super("alert crash");
		}
	}

	public static class ToastCrash extends ByItself {
		public ToastCrash() {
			super("toast crash");
		}
	}
}
