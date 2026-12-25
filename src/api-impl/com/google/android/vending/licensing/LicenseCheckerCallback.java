/* SPDX-License-Identifier: MIT */
package com.google.android.vending.licensing;

/** The app's side of {@link LicenseChecker#checkAccess}. */
public interface LicenseCheckerCallback {
    int ERROR_INVALID_PACKAGE_NAME = 1;
    int ERROR_NON_MATCHING_UID = 2;
    int ERROR_NOT_MARKET_MANAGED = 3;
    int ERROR_CHECK_IN_PROGRESS = 4;
    int ERROR_INVALID_PUBLIC_KEY = 5;
    int ERROR_MISSING_PERMISSION = 6;

    void allow(int reason);

    void dontAllow(int reason);

    /** @param errorCode one of the {@code ERROR_*} constants */
    void applicationError(int errorCode);
}
