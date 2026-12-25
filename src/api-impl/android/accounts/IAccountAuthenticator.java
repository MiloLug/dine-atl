/*
 * Copyright (C) 2009 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * From core/java/android/accounts/IAccountAuthenticator.aidl at android-security-10.0.0_r75, modified.
 */

package android.accounts;

import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.IInterface;
import android.os.RemoteException;

/**
 * Service that allows the interaction with an authentication server.
 * @hide
 */
public interface IAccountAuthenticator extends IInterface {
    /**
     * prompts the user for account information and adds the result to the IAccountManager
     */
    void addAccount(IAccountAuthenticatorResponse response, String accountType,
        String authTokenType, String[] requiredFeatures, Bundle options) throws RemoteException;

    /**
     * prompts the user for the credentials of the account
     */
    void confirmCredentials(IAccountAuthenticatorResponse response, Account account,
        Bundle options) throws RemoteException;

    /**
     * gets the password by either prompting the user or querying the IAccountManager
     */
    void getAuthToken(IAccountAuthenticatorResponse response, Account account,
        String authTokenType, Bundle options) throws RemoteException;

    /**
     * Gets the user-visible label of the given authtoken type.
     */
    void getAuthTokenLabel(IAccountAuthenticatorResponse response, String authTokenType) throws RemoteException;

    /**
     * prompts the user for a new password and writes it to the IAccountManager
     */
    void updateCredentials(IAccountAuthenticatorResponse response, Account account,
        String authTokenType, Bundle options) throws RemoteException;

    /**
     * launches an activity that lets the user edit and set the properties for an authenticator
     */
    void editProperties(IAccountAuthenticatorResponse response, String accountType) throws RemoteException;

    /**
     * returns a Bundle where the boolean value BOOLEAN_RESULT_KEY is set if the account has the
     * specified features
     */
    void hasFeatures(IAccountAuthenticatorResponse response, Account account, 
        String[] features) throws RemoteException;

    /**
     * Gets whether or not the account is allowed to be removed.
     */
    void getAccountRemovalAllowed(IAccountAuthenticatorResponse response, Account account) throws RemoteException;

    /**
     * Returns a Bundle containing the required credentials to copy the account across users.
     */
    void getAccountCredentialsForCloning(IAccountAuthenticatorResponse response,
            Account account) throws RemoteException;

    /**
     * Uses the Bundle containing credentials from another instance of the authenticator to create
     * a copy of the account on this user.
     */
    void addAccountFromCredentials(IAccountAuthenticatorResponse response, Account account,
            Bundle accountCredentials) throws RemoteException;

    /**
     * Starts the add account session by prompting the user for account information
     * and return a Bundle containing data to finish the session later.
     */
    void startAddAccountSession(IAccountAuthenticatorResponse response, String accountType,
        String authTokenType, String[] requiredFeatures, Bundle options) throws RemoteException;

    /**
     * Prompts the user for a new password but does not write it to the IAccountManager.
     */
    void startUpdateCredentialsSession(IAccountAuthenticatorResponse response, Account account,
        String authTokenType, Bundle options) throws RemoteException;

    /**
     * Finishes the session started by startAddAccountSession(...) or
     * startUpdateCredentialsSession(...) by adding account to or updating local credentials
     * in the IAccountManager.
     */
    void finishSession(IAccountAuthenticatorResponse response, String accountType,
        Bundle sessionBundle) throws RemoteException;

    /**
     * Checks if the credentials of the provided account should be updated.
     */
    void isCredentialsUpdateSuggested(IAccountAuthenticatorResponse response, Account account,
        String statusToken) throws RemoteException;

    /** What the aidl compiler makes, without transactions: nobody calls from another process. */
    abstract class Stub extends Binder implements IAccountAuthenticator {
        private static final String DESCRIPTOR = "android.accounts.IAccountAuthenticator";

        public Stub() {
            attachInterface(this, DESCRIPTOR);
        }

        /** The object itself: client and service share a process. Null for another interface's. */
        public static IAccountAuthenticator asInterface(IBinder binder) {
            if (binder == null) {
                return null;
            }
            IInterface local = binder.queryLocalInterface(DESCRIPTOR);
            return local instanceof IAccountAuthenticator ? (IAccountAuthenticator) local : null;
        }

        @Override
        public IBinder asBinder() {
            return this;
        }
    }
}
