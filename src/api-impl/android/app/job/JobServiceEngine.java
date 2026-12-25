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
 * The API of core/java/android/app/job/JobServiceEngine.java at android-security-10.0.0_r75.
 */

package android.app.job;

import android.app.Service;
import android.os.Binder;
import android.os.IBinder;

/** What a service that isn't a JobService answers a bind with to run jobs. */
public abstract class JobServiceEngine {
    private final JobBinder mBinder = new JobBinder();

    final class JobBinder extends Binder {
        JobServiceEngine engine() {
            return JobServiceEngine.this;
        }
    }

    public JobServiceEngine(Service service) {
    }

    public final IBinder getBinder() {
        return mBinder;
    }

    public abstract boolean onStartJob(JobParameters params);

    public abstract boolean onStopJob(JobParameters params);

    public void jobFinished(JobParameters params, boolean needsReschedule) {
        params.job().finish(needsReschedule);
    }
}
