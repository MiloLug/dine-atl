/* SPDX-License-Identifier: MIT */
package com.google.android.gms.maps.internal;

import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;

/** What Google's maps library loads from Play Services: there are no maps. */
public class CreatorImpl implements IBinder {
	@Override
	public String getInterfaceDescriptor() {
		return "com.google.android.gms.maps.internal.ICreator";
	}

	@Override
	public IInterface queryLocalInterface(String descriptor) {
		return null; // the caller's proxy goes through transact
	}

	@Override
	public boolean transact(int code, Parcel data, Parcel reply, int flags) {
		if (reply == null) // a one-way call
			return true;
		switch (code) {
			case 3: // a map view
				reply.writeNoException();
				reply.writeStrongBinder(null);
				break;
			case 4: // the camera update factory
				reply.writeNoException();
				reply.writeStrongBinder(new Binder("com.google.android.gms.maps.internal.ICameraUpdateFactoryDelegate"));
				break;
			case 5: // the bitmap descriptor factory
				reply.writeNoException();
				reply.writeStrongBinder(new Binder("com.google.android.gms.maps.model.internal.IBitmapDescriptorFactoryDelegate"));
				break;
			case 6: // these three return nothing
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
		reply.setDataPosition(0);
		return true;
	}
}
