// SPDX-License-Identifier: MIT
package dev.dine.appcode.sharing.real;

import android.atl.ATLTestHooks;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

/* The machine's own browser, sheet and picker: nothing starts one here, a person would have to answer. */
public class OwnShellTest extends android.test.InstrumentationTestCase {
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

	public void testTheHostHasThem() {
		assertEquals("atl/atl.browser", resolved(new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/a"))));
		assertEquals("atl/atl.share", resolved(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "a")));
		assertEquals("atl/atl.picker", resolved(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")));
	}
}
