/* SPDX-License-Identifier: MIT */
package com.google.android.gms.maps.internal;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;

/**
 * Google's maps client library loads this class by its name and casts it to IBinder: an ICreator that
 * has no maps. The library reaches it through transact only.
 */
public class CreatorImpl extends Binder {
	private static IBinder binderOf(String descriptor) {
		Binder binder = new Binder();
		binder.attachInterface(null, descriptor);
		return binder;
	}

	public CreatorImpl() {
		attachInterface(null, "com.google.android.gms.maps.internal.ICreator");
	}

	@Override
	protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
		if (reply == null) // one-way
			return true;
		switch (code) {
			case 3: // a map view
				reply.writeNoException();
				reply.writeStrongBinder(null);
				break;
			case 4:
				reply.writeNoException();
				reply.writeStrongBinder(binderOf("com.google.android.gms.maps.internal.ICameraUpdateFactoryDelegate"));
				break;
			case 5:
				reply.writeNoException();
				reply.writeStrongBinder(binderOf("com.google.android.gms.maps.model.internal.IBitmapDescriptorFactoryDelegate"));
				break;
			case 6:
			case 10:
			case 12:
				reply.writeNoException();
				break;
			case 9: // the renderer's type
				reply.writeNoException();
				reply.writeInt(0);
				break;
			default:
				reply.writeException(new UnsupportedOperationException("ICreator transaction " + code));
		}
		return true;
	}
}
