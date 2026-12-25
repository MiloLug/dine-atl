// SPDX-License-Identifier: MIT
package dev.dine.framework.basics;

import android.app.Instrumentation;
import android.os.Bundle;
import java.lang.reflect.Method;

public class InstrumentationTest extends android.test.InstrumentationTestCase {
	private static String shortMsg(String stream) throws Exception {
		Method nameAbort = Instrumentation.class.getDeclaredMethod("nameAbort", Bundle.class);
		nameAbort.setAccessible(true);
		Bundle results = new Bundle();
		results.putString(Instrumentation.REPORT_KEY_STREAMRESULT, stream);
		nameAbort.invoke(null, results);
		return results.getString("shortMsg");
	}

	public void testTheRunnersAbortIsNamed() throws Exception {
		assertEquals("Test run aborted due to unexpected exception: boom java.lang.Error: boom",
		             shortMsg("\nTest results for X=.Test run aborted due to unexpected exception: boom\njava.lang.Error: boom\n\tat a.B.c(B.java)\n"));
		assertNull(shortMsg("\nTest results for X=.\nTime: 0.1\n\nOK (1 test)"));
	}
}
