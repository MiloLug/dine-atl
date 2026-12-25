// SPDX-License-Identifier: MIT
package dev.dine.framework.basics;

import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Message;
import android.os.Messenger;
import android.os.Parcel;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import junit.framework.TestCase;

/** An in-process Binder's transact, and Messenger over its own and a foreign binder. */
public class BinderTest extends TestCase {
	private static final int CODE = IBinder.FIRST_CALL_TRANSACTION + 7;

	public void testTransactReachesOnTransactWithTheParcelsRewound() throws Exception {
		Binder binder = new Binder() {
			@Override
			protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
				if (code != CODE)
					return false;
				reply.writeInt(data.dataPosition());
				reply.writeInt(data.readInt() * 2);
				return true;
			}
		};
		Parcel data = Parcel.obtain();
		Parcel reply = Parcel.obtain();
		data.writeInt(21);
		assertTrue(binder.transact(CODE, data, reply, 0));
		assertEquals(0, reply.dataPosition());
		assertEquals(0, reply.readInt());
		assertEquals(42, reply.readInt());
		assertFalse(binder.transact(CODE + 1, data, null, 0));
		data.recycle();
		reply.recycle();
	}

	public void testTheCallingUidIsThereOnlyInATransaction() throws Exception {
		try {
			Binder.getCallingUidOrThrow();
			fail("outside a transaction");
		} catch (IllegalStateException e) {
		}
		int[] uid = {-1};
		Binder binder = new Binder() {
			@Override
			protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
				uid[0] = Binder.getCallingUidOrThrow();
				return true;
			}
		};
		assertTrue(binder.transact(CODE, Parcel.obtain(), null, 0));
		assertEquals(android.os.Process.myUid(), uid[0]);
	}

	public void testQueryLocalInterfaceAnswersTheOwner() throws Exception {
		Binder binder = new Binder();
		IInterface owner = () -> binder;
		binder.attachInterface(owner, "dev.dine.IThing");
		assertSame(owner, binder.queryLocalInterface("dev.dine.IThing"));
		assertNull(binder.queryLocalInterface("dev.dine.IOther"));
		assertEquals("dev.dine.IThing", binder.getInterfaceDescriptor());
		Parcel reply = Parcel.obtain();
		assertTrue(binder.transact(IBinder.INTERFACE_TRANSACTION, Parcel.obtain(), reply, 0));
		assertEquals("dev.dine.IThing", reply.readString());
		reply.recycle();
	}

	private static Messenger messengerOn(HandlerThread thread, BlockingQueue<Message> got) {
		return new Messenger(new Handler(thread.getLooper()) {
			@Override
			public void handleMessage(Message msg) {
				// the looper recycles msg once this returns
				got.add(Message.obtain(msg));
			}
		});
	}

	public void testAMessengerOverItsBinderDeliversTheMessageItself() throws Exception {
		HandlerThread thread = new HandlerThread("binder test");
		thread.start();
		try {
			BlockingQueue<Message> got = new ArrayBlockingQueue<>(4);
			Messenger messenger = messengerOn(thread, got);
			Messenger again = new Messenger(messenger.getBinder());
			assertEquals(messenger, again);
			assertEquals(messenger.hashCode(), again.hashCode());
			Bundle obj = new Bundle();
			Message msg = Message.obtain(null, 3, 1, 2, obj);
			again.send(msg);
			Message delivered = got.poll(5, TimeUnit.SECONDS);
			assertNotNull("not delivered", delivered);
			assertEquals(3, delivered.what);
			assertSame(obj, delivered.obj);
		} finally {
			thread.quitSafely();
		}
	}

	public void testAMessengerOverAForeignBinderParcelsTheMessage() throws Exception {
		HandlerThread thread = new HandlerThread("binder test");
		thread.start();
		try {
			BlockingQueue<Message> got = new ArrayBlockingQueue<>(4);
			Messenger replyTo = messengerOn(thread, got);
			int[] seen = new int[2];
			Message[] parcelled = new Message[1];
			Binder foreign = new Binder() {
				@Override
				protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
					seen[0] = code;
					seen[1] = flags;
					data.enforceInterface("android.os.IMessenger");
					if (data.readInt() != 0)
						parcelled[0] = Message.CREATOR.createFromParcel(data);
					return true;
				}
			};
			Message msg = Message.obtain(null, 5, 6, 7);
			Bundle data = new Bundle();
			data.putString("k", "v");
			msg.setData(data);
			msg.replyTo = replyTo;
			new Messenger(foreign).send(msg);
			assertEquals(IBinder.FIRST_CALL_TRANSACTION, seen[0]);
			assertEquals(IBinder.FLAG_ONEWAY, seen[1]);
			Message m = parcelled[0];
			assertNotNull("nothing parcelled", m);
			assertEquals(5, m.what);
			assertEquals(6, m.arg1);
			assertEquals(7, m.arg2);
			assertEquals("v", m.getData().getString("k"));
			assertEquals(replyTo, m.replyTo);
			m.replyTo.send(Message.obtain(null, 8));
			Message reply = got.poll(5, TimeUnit.SECONDS);
			assertNotNull("the reply didn't arrive", reply);
			assertEquals(8, reply.what);
		} finally {
			thread.quitSafely();
		}
	}

	public void testAMessengerTravelsInAParcel() throws Exception {
		HandlerThread thread = new HandlerThread("binder test");
		thread.start();
		try {
			Messenger messenger = messengerOn(thread, new ArrayBlockingQueue<>(1));
			Parcel p = Parcel.obtain();
			p.writeParcelable(messenger, 0);
			Messenger.writeMessengerOrNullToParcel(null, p);
			p.setDataPosition(0);
			assertEquals(messenger, p.readParcelable(Messenger.class.getClassLoader()));
			assertNull(Messenger.readMessengerOrNullFromParcel(p));
			p.recycle();
		} finally {
			thread.quitSafely();
		}
	}
}
