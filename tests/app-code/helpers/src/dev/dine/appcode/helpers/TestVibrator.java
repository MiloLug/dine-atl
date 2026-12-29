// SPDX-License-Identifier: MIT
package dev.dine.appcode.helpers;

import android.atl.ATLTestHooks;
import android.os.SystemClock;

// the device slot's test vibrator, which the VM's apps take in turns: what it was asked, a line each
public final class TestVibrator {
	private final StringBuilder heard = new StringBuilder();

	public TestVibrator(boolean amplitudeControl, int performMs) throws InterruptedException {
		ATLTestHooks.takeVibrator(amplitudeControl, performMs);
	}

	public void release() {
		ATLTestHooks.releaseVibrator();
	}

	// what came so far no more counts
	public void forget() {
		ATLTestHooks.vibratorLog();
		heard.setLength(0);
	}

	public String heard() {
		heard.append(ATLTestHooks.vibratorLog());
		return heard.toString();
	}

	// waits up to 5 s for each line, in this order, the others' calls between them allowed
	public boolean heardInOrder(String... lines) {
		long until = SystemClock.uptimeMillis() + 5000;
		while (true) {
			String log = "\n" + heard();
			int at = 0;
			boolean all = true;
			for (String line : lines) {
				int found = log.indexOf("\n" + line + "\n", at);
				if (found < 0) {
					all = false;
					break;
				}
				at = found + line.length() + 1;
			}
			if (all)
				return true;
			if (SystemClock.uptimeMillis() > until)
				return false;
			SystemClock.sleep(10);
		}
	}
}
