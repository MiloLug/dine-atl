/* SPDX-License-Identifier: MIT */

package android.app.backup;

import android.content.Context;

/** Does what AOSP's does when there is no backup service: nothing. */
public class BackupManager {
    public BackupManager(Context context) {}

    public void dataChanged() {}

    public static void dataChanged(String packageName) {}
}
