// SPDX-License-Identifier: MIT
package dev.dine.appcode.background;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Looper;
import android.os.SystemClock;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public class AlarmManagerTest extends android.test.InstrumentationTestCase {
	private static final String ACTION = "dev.dine.appcode.background.ALARM";

	private final BlockingQueue<String> fired = new LinkedBlockingQueue<>();
	private final BroadcastReceiver receiver = new BroadcastReceiver() {
		@Override
		public void onReceive(Context context, Intent intent) {
			fired.add(intent.getStringExtra("name"));
		}
	};
	private Context context;
	private AlarmManager alarms;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		alarms = (AlarmManager)context.getSystemService(Context.ALARM_SERVICE);
		context.registerReceiver(receiver, new IntentFilter(ACTION));
	}

	@Override
	protected void tearDown() throws Exception {
		alarms.cancel(operation("any"));
		context.unregisterReceiver(receiver);
		super.tearDown();
	}

	// equal for every name: extras don't count
	private PendingIntent operation(String name) {
		return PendingIntent.getBroadcast(context, 0, new Intent(ACTION).putExtra("name", name), PendingIntent.FLAG_UPDATE_CURRENT);
	}

	public void testAPastTimeFiresAtOnce() throws InterruptedException {
		alarms.set(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() - 60_000, operation("past"));
		assertEquals("past", fired.poll(5, TimeUnit.SECONDS));
	}

	public void testAnAlarmWaitsForItsTimeAndFiresOnce() throws InterruptedException {
		long start = SystemClock.elapsedRealtime();
		alarms.set(AlarmManager.ELAPSED_REALTIME, start + 300, operation("once"));
		assertEquals("once", fired.poll(5, TimeUnit.SECONDS));
		long took = SystemClock.elapsedRealtime() - start;
		assertTrue("fired after " + took + " ms", took >= 300);
		assertNull(fired.poll(300, TimeUnit.MILLISECONDS));
	}

	public void testAnEqualOperationReplacesAndCancels() throws InterruptedException {
		long now = SystemClock.elapsedRealtime();
		alarms.set(AlarmManager.ELAPSED_REALTIME, now + 200, operation("first"));
		alarms.set(AlarmManager.ELAPSED_REALTIME, now + 250, operation("second"));
		assertEquals("second", fired.poll(5, TimeUnit.SECONDS));
		assertNull(fired.poll(200, TimeUnit.MILLISECONDS));

		alarms.set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + 200, operation("cancelled"));
		// another manager of the app reaches it
		((AlarmManager)context.getSystemService(Context.ALARM_SERVICE)).cancel(operation("any"));
		assertNull(fired.poll(500, TimeUnit.MILLISECONDS));
	}

	public void testARepeatingAlarmGoesOnUntilItsOperationIsCancelled() throws InterruptedException {
		PendingIntent operation = operation("tick");
		alarms.setRepeating(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime(), 50, operation);
		for (int i = 0; i < 4; i++)
			assertEquals("tick", fired.poll(5, TimeUnit.SECONDS));
		operation.cancel();
		getInstrumentation().waitForIdleSync();
		fired.clear();
		assertNull(fired.poll(300, TimeUnit.MILLISECONDS));
	}

	public void testAListenerIsCalledOnTheMainThread() throws InterruptedException {
		AlarmManager.OnAlarmListener listener = new AlarmManager.OnAlarmListener() {
			@Override
			public void onAlarm() {
				fired.add(Looper.myLooper() == Looper.getMainLooper() ? "main" : "other");
			}
		};
		alarms.setExact(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + 50, "tag", listener, null);
		assertEquals("main", fired.poll(5, TimeUnit.SECONDS));
		alarms.setExact(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + 200, "tag", listener, null);
		alarms.cancel(listener);
		assertNull(fired.poll(500, TimeUnit.MILLISECONDS));
	}
}
