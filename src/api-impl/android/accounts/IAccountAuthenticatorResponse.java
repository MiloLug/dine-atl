/*
 * Portions Copyright (C) 2009 The Android Open Source Project, from
 * core/java/android/accounts/IAccountAuthenticatorResponse.aidl at android-security-10.0.0_r75,
 * Apache License 2.0; see doc/AOSP.md.
 */
package android.accounts;

import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.IInterface;
import android.os.RemoteException;

/** @hide */
public interface IAccountAuthenticatorResponse extends IInterface {
	void onResult(Bundle value) throws RemoteException;
	void onRequestContinued() throws RemoteException;
	void onError(int errorCode, String errorMessage) throws RemoteException;

	/** A binder of this process: it serves no transactions (:=general-todo::ATL-341=:). */
	public static abstract class Stub extends Binder implements IAccountAuthenticatorResponse {
		private static final String DESCRIPTOR = "android.accounts.IAccountAuthenticatorResponse";

		public Stub() {
			attachInterface(this, DESCRIPTOR);
		}

		public static IAccountAuthenticatorResponse asInterface(IBinder obj) {
			return obj != null ? (IAccountAuthenticatorResponse)obj.queryLocalInterface(DESCRIPTOR) : null;
		}

		@Override
		public IBinder asBinder() {
			return this;
		}
	}
}
