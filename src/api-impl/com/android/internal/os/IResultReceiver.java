/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * core/java/com/android/internal/os/IResultReceiver.aidl at android-17.0.0_r2 (its generated Stub and
 * Proxy), Apache License 2.0; see licensing/AOSP.md.
 */
package com.android.internal.os;

import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.RemoteException;

/** @hide */
public interface IResultReceiver extends IInterface {
	void send(int resultCode, Bundle resultData) throws RemoteException;

	/* Copyright (C) 2006 The Android Open Source Project: the oneway AIDL protocol */
	abstract class Stub extends Binder implements IResultReceiver {
		private static final String DESCRIPTOR = "com.android.internal.os.IResultReceiver";
		static final int TRANSACTION_send = IBinder.FIRST_CALL_TRANSACTION;

		public Stub() {
			attachInterface(this, DESCRIPTOR);
		}

		public static IResultReceiver asInterface(IBinder obj) {
			if (obj == null)
				return null;
			IInterface iin = obj.queryLocalInterface(DESCRIPTOR);
			if (iin instanceof IResultReceiver)
				return (IResultReceiver)iin;
			return new Proxy(obj);
		}

		@Override
		public IBinder asBinder() {
			return this;
		}

		@Override
		protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
			switch (code) {
				case INTERFACE_TRANSACTION:
					reply.writeString(DESCRIPTOR);
					return true;
				case TRANSACTION_send:
					data.enforceInterface(DESCRIPTOR);
					int resultCode = data.readInt();
					send(resultCode, data.readInt() != 0 ? Bundle.CREATOR.createFromParcel(data) : null);
					return true;
			}
			return super.onTransact(code, data, reply, flags);
		}

		private static final class Proxy implements IResultReceiver {
			private final IBinder mRemote;

			Proxy(IBinder remote) {
				mRemote = remote;
			}

			@Override
			public IBinder asBinder() {
				return mRemote;
			}

			@Override
			public void send(int resultCode, Bundle resultData) throws RemoteException {
				Parcel data = Parcel.obtain();
				try {
					data.writeInterfaceToken(DESCRIPTOR);
					data.writeInt(resultCode);
					if (resultData != null) {
						data.writeInt(1);
						resultData.writeToParcel(data, 0);
					} else {
						data.writeInt(0);
					}
					mRemote.transact(TRANSACTION_send, data, null, IBinder.FLAG_ONEWAY);
				} finally {
					data.recycle();
				}
			}
		}
	}
}
