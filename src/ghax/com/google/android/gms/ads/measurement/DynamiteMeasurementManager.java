/* SPDX-License-Identifier: MIT */
package com.google.android.gms.ads.measurement;

import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;

/** In place of the class in Google's ads library, which loads its code from Play Services: measures nothing. */
public class DynamiteMeasurementManager implements IBinder {
	public void initialize() {
	}

	@Override
	public String getInterfaceDescriptor() {
		return "com.google.android.gms.ads.measurement.IMeasurementManager";
	}

	@Override
	public IInterface queryLocalInterface(String descriptor) {
		return null; // the caller's proxy goes through transact
	}

	@Override
	public boolean transact(int code, Parcel data, Parcel reply, int flags) {
		if (reply != null) {
			reply.writeNoException();
			reply.setDataPosition(0);
		}
		return true;
	}
}
