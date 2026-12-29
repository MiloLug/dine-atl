// SPDX-License-Identifier: MIT
package dev.dine.appcode.sharing.none;

import android.content.ActivityNotFoundException;
import android.atl.ATLTestHooks;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

/* What Android answers on a machine without a browser and an app that shares. */
public class NoShellTest extends android.test.InstrumentationTestCase {
	private Context context;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		ATLTestHooks.takeMachine();
	}

	@Override
	protected void tearDown() throws Exception {
		ATLTestHooks.releaseMachine();
		super.tearDown();
	}

	private String resolved(Intent intent) {
		ComponentName name = intent.resolveActivity(context.getPackageManager());
		return name != null ? name.flattenToString() : null;
	}

	private void assertNothingStarts(Intent intent) {
		assertNull(resolved(intent));
		try {
			context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
			fail("started " + intent);
		} catch (ActivityNotFoundException e) {
			assertEquals("No Activity found to handle " + intent, e.getMessage());
		}
	}

	public void testNoBrowserAndNoSheet() {
		assertNothingStarts(new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/a")));
		assertNothingStarts(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "a"));
	}
}
