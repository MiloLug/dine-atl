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
 * From core/java/android/accounts/IAccountAuthenticatorResponse.aidl at android-security-10.0.0_r75, modified.
 */

package android.accounts;

import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.IInterface;
import android.os.RemoteException;

/**
 * The interface used to return responses from an {@link IAccountAuthenticator}
 * @hide
 */
public interface IAccountAuthenticatorResponse extends IInterface {
    void onResult(Bundle value) throws RemoteException;
    void onRequestContinued() throws RemoteException;
    void onError(int errorCode, String errorMessage) throws RemoteException;

    /** What the aidl compiler makes, without transactions: nobody calls from another process. */
    abstract class Stub extends Binder implements IAccountAuthenticatorResponse {
        private static final String DESCRIPTOR = "android.accounts.IAccountAuthenticatorResponse";

        public Stub() {
            attachInterface(this, DESCRIPTOR);
        }

        /** The object itself: client and service share a process. Null for another interface's. */
        public static IAccountAuthenticatorResponse asInterface(IBinder binder) {
            if (binder == null) {
                return null;
            }
            IInterface local = binder.queryLocalInterface(DESCRIPTOR);
            return local instanceof IAccountAuthenticatorResponse ? (IAccountAuthenticatorResponse) local : null;
        }

        @Override
        public IBinder asBinder() {
            return this;
        }
    }
}
