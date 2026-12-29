// SPDX-License-Identifier: MIT
package dev.dine.appcode.isolation.target29;

import android.atl.ATLLoadedApp;
import android.atl.ATLLoadedAppManager;
import android.atl.ATLTestHooks;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import junit.framework.TestCase;

// the build's process_mode, which the harness names in DINE_TEST_PROCESS_MODE
public class ProcessModeTest extends TestCase {
	private static boolean oneProcess() {
		String mode = System.getenv("DINE_TEST_PROCESS_MODE");
		assertTrue("DINE_TEST_PROCESS_MODE=" + mode, "one-process".equals(mode) || "per-process".equals(mode));
		return "one-process".equals(mode);
	}

	public void testJavaReadsTheMode() {
		assertEquals(oneProcess(), ATLLoadedAppManager.isOneProcess());
	}

	// a thread that names no group could be any app's when several share the process
	public void testNativeThreadsWithoutAGroupHaveAnAppInThePerProcessModeOnly() {
		assertSame(oneProcess() ? null : ATLLoadedApp.ofCurrentThread(), ATLTestHooks.attachedApp());
	}

	public void testTheOneProcessModeHasNoJit() throws Exception {
		if (!oneProcess() || !new File("/proc").exists()) // iOS has none
			return;
		int read = 0;
		for (File task : new File("/proc/self/task").listFiles()) {
			String name;
			try {
				name = new String(Files.readAllBytes(new File(task, "comm").toPath()), StandardCharsets.UTF_8);
			} catch (IOException e) { // the thread ended
				continue;
			}
			read++;
			assertFalse(name, name.startsWith("Jit"));
		}
		assertTrue("no thread's name read", read > 0);
	}
}
