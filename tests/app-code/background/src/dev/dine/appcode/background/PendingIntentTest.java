// SPDX-License-Identifier: MIT
package dev.dine.appcode.background;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public class PendingIntentTest extends android.test.InstrumentationTestCase {
	private static final String ACTION = "dev.dine.appcode.background.PENDING";

	private Context context;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
	}

	private PendingIntent broadcast(int requestCode, String extra, int flags) {
		return PendingIntent.getBroadcast(context, requestCode, new Intent(ACTION).putExtra("extra", extra), flags);
	}

	public void testExtrasDontMakeAnotherRequest() {
		PendingIntent first = broadcast(1, "a", 0);
		assertEquals(first, broadcast(1, "b", 0));
		assertEquals(first.hashCode(), broadcast(1, "b", 0).hashCode());
		assertFalse(first.equals(broadcast(2, "a", 0)));
		assertFalse("immutable", first.equals(broadcast(1, "a", PendingIntent.FLAG_IMMUTABLE)));
		assertFalse(first.equals(PendingIntent.getService(context, 1, new Intent(ACTION), 0)));
	}

	public void testNoCreate() {
		assertNull(broadcast(3, "a", PendingIntent.FLAG_NO_CREATE));
		PendingIntent made = broadcast(3, "a", 0);
		assertEquals(made, broadcast(3, "a", PendingIntent.FLAG_NO_CREATE));
	}

	public void testUpdateCurrentReachesTheHolder() throws Exception {
		final BlockingQueue<String> got = new LinkedBlockingQueue<>();
		BroadcastReceiver receiver = new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				got.add(intent.getStringExtra("extra"));
			}
		};
		context.registerReceiver(receiver, new IntentFilter(ACTION));
		try {
			PendingIntent held = broadcast(4, "old", 0);
			broadcast(4, "ignored", 0);
			held.send();
			assertEquals("old", got.poll(5, TimeUnit.SECONDS));
			broadcast(4, "new", PendingIntent.FLAG_UPDATE_CURRENT);
			held.send();
			assertEquals("new", got.poll(5, TimeUnit.SECONDS));
		} finally {
			context.unregisterReceiver(receiver);
		}
	}

	private static void assertCancelled(PendingIntent intent) {
		try {
			intent.send();
		} catch (PendingIntent.CanceledException expected) {
			return;
		}
		fail("sent " + intent);
	}

	public void testCancelledOnesDontSend() throws Exception {
		PendingIntent cancelled = broadcast(5, "a", 0);
		cancelled.cancel();
		assertCancelled(cancelled);

		PendingIntent replaced = broadcast(6, "a", 0);
		PendingIntent current = broadcast(6, "a", PendingIntent.FLAG_CANCEL_CURRENT);
		assertCancelled(replaced);
		current.send();

		PendingIntent once = broadcast(7, "a", PendingIntent.FLAG_ONE_SHOT);
		once.send();
		assertCancelled(once);
	}

	public void testGetIntentIsACopyOfTheHeldIntent() throws Exception {
		PendingIntent held = PendingIntent.getActivities(context, 8,
		                                                 new Intent[] {new Intent("first"), new Intent(ACTION).putExtra("extra", "old")}, 0);
		Intent copy = held.getIntent();
		assertEquals(ACTION, copy.getAction());
		assertEquals("old", copy.getStringExtra("extra"));
		copy.putExtra("extra", "changed").setAction("changed");
		assertEquals("old", held.getIntent().getStringExtra("extra"));
		assertEquals(ACTION, held.getIntent().getAction());

		PendingIntent sent = broadcast(9, "old", 0);
		sent.send(context, 0, new Intent().putExtra("filled", true));
		assertFalse("a send's fill-in", sent.getIntent().hasExtra("filled"));
		broadcast(9, "new", PendingIntent.FLAG_UPDATE_CURRENT);
		assertEquals("new", sent.getIntent().getStringExtra("extra"));
	}
}
