/* SPDX-License-Identifier: MIT */

package android.app.backup;

import android.content.Context;
import android.content.ContextWrapper;
import android.os.UserHandle;

/** There is no backup service: nothing makes an agent or calls one. */
public abstract class BackupAgent extends ContextWrapper {
    public static final int FLAG_CLIENT_SIDE_ENCRYPTION_ENABLED = 1;
    public static final int FLAG_DEVICE_TO_DEVICE_TRANSFER = 2;

    public BackupAgent() {
        super(null);
    }

    public void onCreate() {}

    /** @hide */
    public void onCreate(UserHandle user) {
        onCreate();
    }

    public void onDestroy() {}

    public void onQuotaExceeded(long backupDataBytes, long quotaBytes) {}

    public void onRestoreFinished() {}

    /** @hide */
    public void attach(Context context) {
        attachBaseContext(context);
    }
}
