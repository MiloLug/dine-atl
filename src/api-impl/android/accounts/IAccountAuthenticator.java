/*
 * Portions Copyright (C) 2009 The Android Open Source Project, from
 * core/java/android/accounts/IAccountAuthenticator.aidl at android-security-10.0.0_r75,
 * Apache License 2.0; see doc/AOSP.md.
 */
package android.accounts;

import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.IInterface;
import android.os.RemoteException;

/** @hide */
public interface IAccountAuthenticator extends IInterface {
	void addAccount(IAccountAuthenticatorResponse response, String accountType, String authTokenType,
	                String[] requiredFeatures, Bundle options) throws RemoteException;
	void confirmCredentials(IAccountAuthenticatorResponse response, Account account, Bundle options) throws RemoteException;
	void getAuthToken(IAccountAuthenticatorResponse response, Account account, String authTokenType, Bundle options)
	    throws RemoteException;
	void getAuthTokenLabel(IAccountAuthenticatorResponse response, String authTokenType) throws RemoteException;
	void updateCredentials(IAccountAuthenticatorResponse response, Account account, String authTokenType, Bundle options)
	    throws RemoteException;
	void editProperties(IAccountAuthenticatorResponse response, String accountType) throws RemoteException;
	void hasFeatures(IAccountAuthenticatorResponse response, Account account, String[] features) throws RemoteException;
	void getAccountRemovalAllowed(IAccountAuthenticatorResponse response, Account account) throws RemoteException;
	void getAccountCredentialsForCloning(IAccountAuthenticatorResponse response, Account account) throws RemoteException;
	void addAccountFromCredentials(IAccountAuthenticatorResponse response, Account account, Bundle accountCredentials)
	    throws RemoteException;
	void startAddAccountSession(IAccountAuthenticatorResponse response, String accountType, String authTokenType,
	                            String[] requiredFeatures, Bundle options) throws RemoteException;
	void startUpdateCredentialsSession(IAccountAuthenticatorResponse response, Account account, String authTokenType,
	                                   Bundle options) throws RemoteException;
	void finishSession(IAccountAuthenticatorResponse response, String accountType, Bundle sessionBundle) throws RemoteException;
	void isCredentialsUpdateSuggested(IAccountAuthenticatorResponse response, Account account, String statusToken)
	    throws RemoteException;

	/** A binder of this process: it serves no transactions (:=general-todo::ATL-341=:). */
	public static abstract class Stub extends Binder implements IAccountAuthenticator {
		private static final String DESCRIPTOR = "android.accounts.IAccountAuthenticator";

		public Stub() {
			attachInterface(this, DESCRIPTOR);
		}

		@Override
		public IBinder asBinder() {
			return this;
		}
	}
}
