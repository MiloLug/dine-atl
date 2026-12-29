// SPDX-License-Identifier: MIT
package dev.dine.appcode.activities;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import dev.dine.appcode.helpers.TopActivity;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Context's receivers and activity starts within this app. */
public class ContextTest extends android.test.InstrumentationTestCase {
	private static final String PKG = "dev.dine.appcode.activities";
	// longer than a posted call through the main loop takes
	private static final int SETTLE_MS = 300;

	private Context context;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
	}

	private static final class Recorder extends BroadcastReceiver {
		private final List<String> heard;
		private final String name;

		Recorder(List<String> heard, String name) {
			this.heard = heard;
			this.name = name;
		}

		@Override
		public void onReceive(Context context, Intent intent) {
			heard.add(name);
		}
	}

	// the behaviour spec's stub row: at least as the two-argument form
	public void testTheLongRegistrationsHear() throws Exception {
		List<String> heard = Collections.synchronizedList(new ArrayList<>());
		BroadcastReceiver withHandler = new Recorder(heard, "five");
		BroadcastReceiver withFlags = new Recorder(heard, "three");
		context.registerReceiver(withHandler, new IntentFilter(PKG + ".LONG"), null, null, 0);
		context.registerReceiver(withFlags, new IntentFilter(PKG + ".LONG"), 0);
		try {
			context.sendBroadcast(new Intent(PKG + ".LONG"));
			for (long end = System.currentTimeMillis() + 5000; heard.size() < 2 && System.currentTimeMillis() < end;)
				Thread.sleep(10);
		} finally {
			context.unregisterReceiver(withHandler);
			context.unregisterReceiver(withFlags);
		}
		assertEquals(2, heard.size());
		assertTrue(heard.containsAll(Arrays.asList("five", "three")));
	}

	public void testClearTopTakesTheInstance() throws Exception {
		TopActivity.created = 0;
		TopActivity top = (TopActivity)getInstrumentation().startActivitySync(new Intent(context, TopActivity.class));
		try {
			context.startActivity(new Intent(context, TopActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
			for (long end = System.currentTimeMillis() + 5000; top.new_intents == 0 && System.currentTimeMillis() < end;)
				Thread.sleep(10);
			assertEquals(1, top.new_intents);
			Thread.sleep(SETTLE_MS);
			assertEquals(1, TopActivity.created);
		} finally {
			top.finish();
		}
	}

	// the instance finishes and a new one starts; an expected failure (:=bug-tracker::ATL-130=:)
	public void testClearTopAloneStartsAnew() throws Exception {
		TopActivity.created = 0;
		TopActivity top = (TopActivity)getInstrumentation().startActivitySync(new Intent(context, TopActivity.class));
		try {
			context.startActivity(new Intent(context, TopActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
			for (long end = System.currentTimeMillis() + 5000; top.new_intents == 0 && TopActivity.created == 1 && System.currentTimeMillis() < end;)
				Thread.sleep(10);
			assertEquals(0, top.new_intents);
			assertEquals(2, TopActivity.created);
			assertTrue(top.isFinishing());
		} finally {
			TopActivity.latest.finish();
		}
	}
}
