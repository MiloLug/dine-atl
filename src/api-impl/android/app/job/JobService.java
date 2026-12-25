/*
 * Portions Copyright (C) 2014 The Android Open Source Project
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
 * limitations under the License
 *
 * The API of core/java/android/app/job/JobService.java at android-security-10.0.0_r75.
 */

package android.app.job;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/** The scheduler has one instance per class and app, and calls it directly. */
public abstract class JobService extends Service {
    public static final String PERMISSION_BIND = "android.permission.BIND_JOB_SERVICE";

    /** Final in AOSP; tests/framework overrides it. */
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    public void jobFinished(JobParameters params, boolean wantsReschedule) {
        params.job().finish(wantsReschedule);
    }

    public abstract boolean onStartJob(JobParameters params);

    public abstract boolean onStopJob(JobParameters params);
}
