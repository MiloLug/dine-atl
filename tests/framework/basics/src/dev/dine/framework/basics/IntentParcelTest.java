// SPDX-License-Identifier: MIT
package dev.dine.framework.basics;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.IntentSender;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Message;
import android.os.Messenger;
import android.os.Parcel;
import android.os.RemoteException;
import java.util.Collections;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

/** An Intent and an IntentSender in a parcel, and what a send tells its OnFinished. */
public class IntentParcelTest extends android.test.InstrumentationTestCase {
	private HandlerThread thread;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		thread = new HandlerThread("intent parcel");
		thread.start();
	}

	@Override
	protected void tearDown() throws Exception {
		thread.quitSafely();
		super.tearDown();
	}

	private static Intent full() {
		Intent intent = new Intent("a.ACTION");
		intent.setDataAndType(Uri.parse("content://a/b"), "text/plain");
		intent.setComponent(new ComponentName("p", "p.C"));
		intent.addCategory("a.CATEGORY");
		intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
		intent.setSourceBounds(new Rect(1, 2, 3, 4));
		intent.setSelector(new Intent("a.SELECTOR"));
		intent.setClipData(ClipData.newPlainText("label", "clip"));
		intent.putExtra("text", "value");
		return intent;
	}

	private static void assertFull(Intent intent) {
		assertEquals("a.ACTION", intent.getAction());
		assertEquals("content://a/b", intent.getDataString());
		assertEquals("text/plain", intent.getType());
		assertEquals(new ComponentName("p", "p.C"), intent.getComponent());
		assertEquals(Collections.singleton("a.CATEGORY"), intent.getCategories());
		assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, intent.getFlags());
		assertEquals(new Rect(1, 2, 3, 4), intent.getSourceBounds());
		assertEquals("a.SELECTOR", intent.getSelector().getAction());
		assertEquals("clip", intent.getClipData().getItemAt(0).getText().toString());
		assertEquals("value", intent.getStringExtra("text"));
	}

	public void testAnIntentParcels() {
		Parcel parcel = Parcel.obtain();
		full().writeToParcel(parcel, 0);
		parcel.setDataPosition(0);
		assertFull(Intent.CREATOR.createFromParcel(parcel));
		assertEquals(0, parcel.dataAvail());
		parcel.recycle();
	}

	// a Binder without a local interface makes the Messenger parcel its message, as another process's does
	public void testAMessagesIntentCrossesABinder() throws Exception {
		BlockingQueue<Message> got = new ArrayBlockingQueue<>(1);
		Messenger target = new Messenger(new Handler(thread.getLooper()) {
			@Override
			public void handleMessage(Message msg) {
				got.add(Message.obtain(msg));
			}
		});
		Binder remote = new Binder() {
			@Override
			protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
				return target.getBinder().transact(code, data, reply, flags);
			}
		};
		new Messenger(remote).send(Message.obtain(null, 1, full()));
		Message message = got.poll(5, TimeUnit.SECONDS);
		assertNotNull("no message", message);
		assertFull((Intent)message.obj);
	}

	public void testASenderParcelsAndReportsWhatItSent() throws Exception {
		Context context = getInstrumentation().getTargetContext();
		Intent base = new Intent("dev.dine.framework.basics.SENT").putExtra("base", 1);
		IntentSender sender = PendingIntent.getBroadcast(context, 0, base, 0).getIntentSender();
		assertEquals(context.getPackageName(), sender.getCreatorPackage());
		Parcel parcel = Parcel.obtain();
		IntentSender.writeIntentSenderOrNullToParcel(sender, parcel);
		IntentSender.writeIntentSenderOrNullToParcel(null, parcel);
		parcel.setDataPosition(0);
		IntentSender copy = IntentSender.readIntentSenderOrNullFromParcel(parcel);
		assertEquals(sender, copy);
		assertNull(IntentSender.readIntentSenderOrNullFromParcel(parcel));
		parcel.recycle();

		BlockingQueue<Intent> received = new ArrayBlockingQueue<>(2);
		BroadcastReceiver receiver = new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				received.add(intent);
			}
		};
		context.registerReceiver(receiver, new IntentFilter(base.getAction()));
		BlockingQueue<Bundle> finished = new ArrayBlockingQueue<>(2);
		copy.sendIntent(null, 7, new Intent().putExtra("filled", 2), (from, sent, code, data, extras) -> {
			Bundle heard = new Bundle(sent.getExtras());
			heard.putInt("code", code);
			heard.putBoolean("on the handler", Thread.currentThread() == thread);
			finished.add(heard);
		}, new Handler(thread.getLooper()));
		Bundle heard = finished.poll(5, TimeUnit.SECONDS);
		Intent arrived = received.poll(5, TimeUnit.SECONDS);
		context.unregisterReceiver(receiver);
		assertNotNull("no broadcast", arrived);
		assertEquals(1, arrived.getIntExtra("base", 0));
		assertEquals(2, arrived.getIntExtra("filled", 0));
		assertNotNull("onSendFinished wasn't called", heard);
		assertEquals(1, heard.getInt("base"));
		assertEquals(2, heard.getInt("filled"));
		assertEquals(7, heard.getInt("code"));
		assertTrue(heard.getBoolean("on the handler"));
		assertFalse("the base intent stays", base.hasExtra("filled"));
	}
}
