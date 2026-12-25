// SPDX-License-Identifier: MIT
package android.app;

import android.atl.ATLLoadedApp;
import android.content.Context;
import android.content.res.Configuration;

/** No thread of its own: each answer is that of the calling thread's app. */
public class ActivityThread {
    private static final ActivityThread sCurrentActivityThread = new ActivityThread();

    public static ActivityThread currentActivityThread() {
        return sCurrentActivityThread;
    }

    public static Application currentApplication() {
        ATLLoadedApp app = ATLLoadedApp.ofCurrentThread();
        return app != null ? app.getApplication() : null;
    }

    public static String currentPackageName() {
        ATLLoadedApp app = ATLLoadedApp.ofCurrentThread();
        return app != null ? app.pkg.packageName : null;
    }

    public static String currentProcessName() {
        ATLLoadedApp app = ATLLoadedApp.ofCurrentThread();
        return app != null ? app.pkg.applicationInfo.processName : null;
    }

    public Application getApplication() {
        return currentApplication();
    }

    /** The system's on a thread of no app. */
    public Configuration getConfiguration() {
        ATLLoadedApp app = ATLLoadedApp.ofCurrentThread();
        return app != null ? app.config : Context.sys_config;
    }
}
