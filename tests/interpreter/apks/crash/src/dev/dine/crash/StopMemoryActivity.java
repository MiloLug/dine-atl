// SPDX-License-Identifier: MIT
package dev.dine.crash;

public class StopMemoryActivity extends StopActivity {
	@Override
	void fail() {
		MemoryActivity.fill();
	}
}
