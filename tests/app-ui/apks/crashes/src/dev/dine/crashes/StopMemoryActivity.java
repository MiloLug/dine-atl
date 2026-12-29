// SPDX-License-Identifier: MIT
package dev.dine.crashes;

public class StopMemoryActivity extends StopActivity {
	@Override
	void fail() {
		MemoryActivity.fill();
	}
}
