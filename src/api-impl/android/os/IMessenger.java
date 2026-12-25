/*
 * Portions Copyright (C) 2008 The Android Open Source Project, from
 * core/java/android/os/IMessenger.aidl at android-security-10.0.0_r75 (its generated Stub and Proxy),
 * Apache License 2.0; see licensing/AOSP.md.
 */
package android.os;

import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

/** @hide */
public interface IMessenger extends IInterface {
	void send(Message msg) throws RemoteException;

	/** Handler's implementation has only {@link #send}: it gets one local binder for as long as that lives. */
	@Override
	default IBinder asBinder() {
		return Stub.localBinderFor(this);
	}

	/* Copyright (C) 2008 The Android Open Source Project: the oneway AIDL protocol */
	public static abstract class Stub extends Binder implements IMessenger {
		private static final String DESCRIPTOR = "android.os.IMessenger";
		static final int TRANSACTION_send = IBinder.FIRST_CALL_TRANSACTION;

		private static final WeakHashMap<IMessenger, WeakReference<Local>> sLocal = new WeakHashMap<>();

		public Stub() {
			attachInterface(this, DESCRIPTOR);
		}

		public static IMessenger asInterface(IBinder obj) {
			if (obj == null)
				return null;
			IInterface iin = obj.queryLocalInterface(DESCRIPTOR);
			if (iin instanceof IMessenger)
				return (IMessenger)iin;
			return new Proxy(obj);
		}

		static IBinder localBinderFor(IMessenger target) {
			synchronized (sLocal) {
				WeakReference<Local> ref = sLocal.get(target);
				Local binder = (ref != null) ? ref.get() : null;
				if (binder == null) {
					binder = new Local(target);
					sLocal.put(target, new WeakReference<>(binder));
				}
				return binder;
			}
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
					send(data.readInt() != 0 ? Message.CREATOR.createFromParcel(data) : null);
					return true;
			}
			return super.onTransact(code, data, reply, flags);
		}

		/** Answers {@code target} for the descriptor, so a Messenger over it delivers the Message itself. */
		private static final class Local extends Stub {
			private final IMessenger mTarget;

			Local(IMessenger target) {
				mTarget = target;
				attachInterface(target, DESCRIPTOR);
			}

			@Override
			public void send(Message msg) throws RemoteException {
				mTarget.send(msg);
			}
		}

		private static final class Proxy implements IMessenger {
			private final IBinder mRemote;

			Proxy(IBinder remote) {
				mRemote = remote;
			}

			@Override
			public IBinder asBinder() {
				return mRemote;
			}

			@Override
			public void send(Message msg) throws RemoteException {
				Parcel data = Parcel.obtain();
				try {
					data.writeInterfaceToken(DESCRIPTOR);
					if (msg != null) {
						data.writeInt(1);
						msg.writeToParcel(data, 0);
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
