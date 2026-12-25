/*
 * Portions Copyright (C) 2009 The Android Open Source Project, from
 * core/java/android/accounts/IAccountManagerResponse.aidl at android-security-10.0.0_r75,
 * Apache License 2.0; see licensing/AOSP.md.
 */
package android.accounts;

import android.os.Bundle;

/** @hide ATLAccounts' answer to one request; called in the process, so no binder. */
public interface IAccountManagerResponse {
	void onResult(Bundle value);
	void onError(int errorCode, String errorMessage);
}
