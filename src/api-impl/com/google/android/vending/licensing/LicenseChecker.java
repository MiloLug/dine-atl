/* SPDX-License-Identifier: MIT */
package com.google.android.vending.licensing;

import android.content.Context;

/** Answers "licensed" without a check: there is no Google Play to ask (doc/GooglePlayLibraries.md). */
public class LicenseChecker {
    private static final int LICENSED = 0x0100;

    public LicenseChecker(Context context, Policy policy, String encodedPublicKey) {
    }

    public void checkAccess(LicenseCheckerCallback callback) {
        callback.allow(LICENSED);
    }
}
