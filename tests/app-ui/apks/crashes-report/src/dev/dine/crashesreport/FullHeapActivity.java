// SPDX-License-Identifier: MIT
package dev.dine.crashesreport;

import android.atl.ATLTestHooks;
import android.util.Log;

/** OutOfMemoryErrors reported while the heap stays full. */
public class FullHeapActivity extends ReportActivity {
	private static Object[] held;

	// down to the smallest object; the first error, which still had room for its stack trace
	private static OutOfMemoryError fill() {
		OutOfMemoryError first = null;
		for (int length = 1 << 18; length > 0;) {
			try {
				Object[] block = new Object[length];
				block[0] = held;
				held = block;
			} catch (OutOfMemoryError e) {
				if (first == null)
					first = e;
				length /= 2;
			}
		}
		return first;
	}

	private static void reportFull(String name) {
		ATLTestHooks.reportFailure(fill());
		held = null;
		Log.i("failures", "heap " + name);
		logReport();
	}

	@Override
	void run() {
		ATLTestHooks.lastFailureReport(); // the class's initializer makes objects
		reportFull("first");
		ATLTestHooks.reportFailure(new IllegalStateException("between"));
		reportFull("second");
		ATLTestHooks.dropFailureReserve();
		reportFull("without the reserve");
	}
}
