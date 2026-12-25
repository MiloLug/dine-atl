// SPDX-License-Identifier: MIT
package dev.dine.framework.basics;

import android.content.Context;
import android.os.IBinder;
import android.os.Parcel;

/** gstub's ICreator, reached as Google's maps client library does: by name, then through transact. */
public class MapsCreatorTest extends android.test.InstrumentationTestCase {
	private static final String MAPS = "com.google.android.gms.maps.";

	private IBinder creator;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		Context gms = getInstrumentation().getTargetContext().createPackageContext(
		    "com.google.android.gms", Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY);
		creator = (IBinder)gms.getClassLoader().loadClass(MAPS + "internal.CreatorImpl").newInstance();
	}

	private Parcel transact(int code) throws Exception {
		Parcel data = Parcel.obtain();
		Parcel reply = Parcel.obtain();
		data.writeInterfaceToken(creator.getInterfaceDescriptor());
		assertTrue("transact " + code, creator.transact(code, data, reply, 0));
		data.recycle();
		reply.setDataPosition(0);
		return reply;
	}

	public void testTheBinderHasNoLocalInterface() throws Exception {
		assertEquals(MAPS + "internal.ICreator", creator.getInterfaceDescriptor());
		assertNull(creator.queryLocalInterface(creator.getInterfaceDescriptor()));
	}

	public void testThereIsNoMap() throws Exception {
		Parcel reply = transact(3);
		reply.readException();
		assertNull(reply.readStrongBinder());
	}

	public void testTheFactories() throws Exception {
		String[] descriptors = {"internal.ICameraUpdateFactoryDelegate", "model.internal.IBitmapDescriptorFactoryDelegate"};
		for (int i = 0; i < descriptors.length; i++) {
			Parcel reply = transact(4 + i);
			reply.readException();
			IBinder factory = reply.readStrongBinder();
			assertEquals(MAPS + descriptors[i], factory.getInterfaceDescriptor());
			assertNull(factory.queryLocalInterface(MAPS + descriptors[i]));
		}
	}

	public void testThePlainReplies() throws Exception {
		for (int code : new int[] {6, 10, 12}) {
			Parcel reply = transact(code);
			reply.readException();
			assertEquals("reply of " + code, 0, reply.dataAvail());
		}
		Parcel reply = transact(9);
		reply.readException();
		assertEquals(0, reply.readInt());
	}

	public void testAnotherCodeIsUnsupported() throws Exception {
		Parcel reply = transact(77);
		try {
			reply.readException();
			fail("no exception");
		} catch (UnsupportedOperationException e) {
			assertTrue(e.getMessage(), e.getMessage().contains("77"));
		}
	}

	public void testAOneWayCall() throws Exception {
		for (int code : new int[] {3, 4, 9, 77})
			assertTrue("one-way " + code, creator.transact(code, Parcel.obtain(), null, IBinder.FLAG_ONEWAY));
	}
}
