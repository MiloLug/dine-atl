/*
 * Portions Copyright (C) 2007 The Android Open Source Project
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
 * The API of core/java/android/app/KeyguardManager.java at android-17.0.0_r2.
 */

package android.app;

import android.content.Intent;
import android.os.Handler;

/** A device without a lock screen, as far as an app can tell. */
public class KeyguardManager {
    public class KeyguardLock {
        public KeyguardLock() {
        }

        public void disableKeyguard() {
        }

        public void reenableKeyguard() {
        }
    }

    public interface OnKeyguardExitResult {
        void onKeyguardExitResult(boolean success);
    }

    public abstract static class KeyguardDismissCallback {
        public void onDismissError() {
        }

        public void onDismissSucceeded() {
        }

        public void onDismissCancelled() {
        }
    }

    public KeyguardLock newKeyguardLock(String tag) {
        return new KeyguardLock();
    }

    public boolean isKeyguardLocked() {
        return false;
    }

    public boolean isKeyguardSecure() {
        return false;
    }

    public boolean inKeyguardRestrictedInputMode() {
        return false;
    }

    public boolean isDeviceLocked() {
        return false;
    }

    public boolean isDeviceSecure() {
        return false;
    }

    /** Null: there is no credential to confirm. */
    public Intent createConfirmDeviceCredentialIntent(CharSequence title, CharSequence description) {
        return null;
    }

    /** An error, as on Android for a device that isn't locked. */
    public void requestDismissKeyguard(Activity activity, KeyguardDismissCallback callback) {
        if (callback != null) {
            new Handler(activity.getMainLooper()).post(callback::onDismissError);
        }
    }

    public void exitKeyguardSecurely(OnKeyguardExitResult callback) {
        if (callback != null) {
            callback.onKeyguardExitResult(false);
        }
    }
}
