// SPDX-License-Identifier: MIT
package android.app;

/** The calling thread's app. */
public class AppGlobals {
    public static Application getInitialApplication() {
        return ActivityThread.currentApplication();
    }

    public static String getInitialPackage() {
        return ActivityThread.currentPackageName();
    }
}
