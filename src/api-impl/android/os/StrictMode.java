/*
 * Portions Copyright (C) 2010 The Android Open Source Project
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
 * The API of core/java/android/os/StrictMode.java at android-17.0.0_r2.
 */

package android.os;

import android.os.strictmode.Violation;
import java.util.concurrent.Executor;

/**
 * Detects nothing and keeps no policy. A policy is a static of the VM or of libcore's BlockGuard,
 * and one app's penaltyDeath would end the other apps too.
 */
public final class StrictMode {
    private StrictMode() {}

    public interface OnThreadViolationListener {
        void onThreadViolation(Violation v);
    }

    public interface OnVmViolationListener {
        void onVmViolation(Violation v);
    }

    public static final class ThreadPolicy {
        /** @hide */
        public static final ThreadPolicy LAX = new ThreadPolicy();

        private ThreadPolicy() {}

        @Override
        public String toString() {
            return "[StrictMode.ThreadPolicy; mask=0]";
        }

        public static final class Builder {
            public Builder() {}

            public Builder(ThreadPolicy policy) {}

            public Builder detectAll() {
                return this;
            }

            public Builder permitAll() {
                return this;
            }

            public Builder detectNetwork() {
                return this;
            }

            public Builder permitNetwork() {
                return this;
            }

            public Builder detectDiskReads() {
                return this;
            }

            public Builder permitDiskReads() {
                return this;
            }

            public Builder detectCustomSlowCalls() {
                return this;
            }

            public Builder permitCustomSlowCalls() {
                return this;
            }

            public Builder permitResourceMismatches() {
                return this;
            }

            public Builder detectUnbufferedIo() {
                return this;
            }

            public Builder permitUnbufferedIo() {
                return this;
            }

            public Builder detectResourceMismatches() {
                return this;
            }

            public Builder detectDiskWrites() {
                return this;
            }

            public Builder permitDiskWrites() {
                return this;
            }

            public Builder detectExplicitGc() {
                return this;
            }

            public Builder permitExplicitGc() {
                return this;
            }

            public Builder penaltyDialog() {
                return this;
            }

            public Builder penaltyDeath() {
                return this;
            }

            public Builder penaltyDeathOnNetwork() {
                return this;
            }

            public Builder penaltyFlashScreen() {
                return this;
            }

            public Builder penaltyLog() {
                return this;
            }

            public Builder penaltyDropBox() {
                return this;
            }

            public Builder penaltyListener(Executor executor, OnThreadViolationListener listener) {
                return this;
            }

            public Builder penaltyListener(OnThreadViolationListener listener, Executor executor) {
                return this;
            }

            public ThreadPolicy build() {
                return LAX;
            }
        }
    }

    public static final class VmPolicy {
        /** @hide */
        public static final VmPolicy LAX = new VmPolicy();

        private VmPolicy() {}

        @Override
        public String toString() {
            return "[StrictMode.VmPolicy; mask=0]";
        }

        public static final class Builder {
            public Builder() {}

            public Builder(VmPolicy policy) {}

            public Builder setClassInstanceLimit(Class<?> klass, int instanceLimit) {
                return this;
            }

            public Builder detectActivityLeaks() {
                return this;
            }

            public Builder permitActivityLeaks() {
                return this;
            }

            public Builder detectNonSdkApiUsage() {
                return this;
            }

            public Builder permitNonSdkApiUsage() {
                return this;
            }

            public Builder detectAll() {
                return this;
            }

            public Builder detectLeakedSqlLiteObjects() {
                return this;
            }

            public Builder detectLeakedClosableObjects() {
                return this;
            }

            public Builder detectLeakedRegistrationObjects() {
                return this;
            }

            public Builder detectFileUriExposure() {
                return this;
            }

            public Builder detectCleartextNetwork() {
                return this;
            }

            public Builder detectContentUriWithoutPermission() {
                return this;
            }

            public Builder detectUntaggedSockets() {
                return this;
            }

            public Builder permitUntaggedSockets() {
                return this;
            }

            public Builder detectImplicitDirectBoot() {
                return this;
            }

            public Builder permitImplicitDirectBoot() {
                return this;
            }

            public Builder detectCredentialProtectedWhileLocked() {
                return this;
            }

            public Builder permitCredentialProtectedWhileLocked() {
                return this;
            }

            public Builder detectIncorrectContextUse() {
                return this;
            }

            public Builder permitIncorrectContextUse() {
                return this;
            }

            public Builder detectUnsafeIntentLaunch() {
                return this;
            }

            public Builder permitUnsafeIntentLaunch() {
                return this;
            }

            public Builder detectBlockedBackgroundActivityLaunch() {
                return this;
            }

            public Builder ignoreBlockedBackgroundActivityLaunch() {
                return this;
            }

            public Builder detectTaskTrampoline() {
                return this;
            }

            public Builder permitTaskTrampoline() {
                return this;
            }

            public Builder detectImplicitUriPermissionGrant() {
                return this;
            }

            public Builder permitImplicitUriPermissionGrant() {
                return this;
            }

            public Builder penaltyDeath() {
                return this;
            }

            public Builder penaltyDeathOnCleartextNetwork() {
                return this;
            }

            public Builder penaltyDeathOnFileUriExposure() {
                return this;
            }

            public Builder penaltyLog() {
                return this;
            }

            public Builder penaltyDropBox() {
                return this;
            }

            public Builder penaltyListener(Executor executor, OnVmViolationListener listener) {
                return this;
            }

            public Builder penaltyListener(OnVmViolationListener listener, Executor executor) {
                return this;
            }

            public VmPolicy build() {
                return LAX;
            }
        }
    }

    public static void setThreadPolicy(ThreadPolicy policy) {}

    public static ThreadPolicy getThreadPolicy() {
        return ThreadPolicy.LAX;
    }

    public static ThreadPolicy allowThreadDiskWrites() {
        return ThreadPolicy.LAX;
    }

    public static ThreadPolicy allowThreadDiskReads() {
        return ThreadPolicy.LAX;
    }

    /** @hide */
    public static ThreadPolicy allowThreadViolations() {
        return ThreadPolicy.LAX;
    }

    public static void setVmPolicy(VmPolicy policy) {}

    public static VmPolicy getVmPolicy() {
        return VmPolicy.LAX;
    }

    /** @hide */
    public static VmPolicy allowVmViolations() {
        return VmPolicy.LAX;
    }

    public static void enableDefaults() {}

    public static void noteSlowCall(String name) {}
}
