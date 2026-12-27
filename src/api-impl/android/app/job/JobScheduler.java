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
 * The API of core/java/android/app/job/JobScheduler.java at android-security-10.0.0_r75.
 */

package android.app.job;

import android.app.ContextImpl;
import android.atl.ATLLoadedApp;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageParser;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/** Runs an app's jobs on its main looper while the app lives; every constraint but time counts as met. */
public class JobScheduler {
    private static final String TAG = "JobScheduler";

    public static final int RESULT_FAILURE = 0;
    public static final int RESULT_SUCCESS = 1;

    private final ATLLoadedApp mApp;

    public JobScheduler(Context context) {
        mApp = context.atl_process_app();
    }

    /**
     * One run of a scheduled job, and the callback in its JobParameters. A repeat is a new one, so
     * an old run's late jobFinished touches nothing. Its state is guarded by the app's pending_jobs,
     * where the current run's {@link #mInfo} stands for it.
     */
    static final class Job extends Binder {
        private static final int WAITING = 0;
        private static final int RUNNING = 1; // from the moment its service is made
        private static final int DONE = 2;

        private final ATLLoadedApp mApp;
        private final Handler mHandler;
        private final JobInfo mInfo;
        private final JobParameters mParams;
        private int mState = WAITING;
        private int mFailures;
        private long mPeriodEnd; // elapsed time, of a periodic job
        private JobService mService;
        private JobServiceEngine mEngine;
        private final ArrayList<JobWorkItem> mPendingWork = new ArrayList<>();
        private final ArrayList<JobWorkItem> mExecutingWork = new ArrayList<>();
        private int mNextWorkId = 1;

        Job(ATLLoadedApp app, JobInfo info) {
            mApp = app;
            mHandler = new Handler(app.main_looper);
            mInfo = info.copy();
            mInfo.run = this;
            mParams = new JobParameters(this, info.getId(), info.getExtras(), info.getTransientExtras(),
                    info.getClipData(), info.getClipGrantFlags(), false /* overrideDeadlineExpired */,
                    null /* triggeredContentUris */, null /* triggeredContentAuthorities */, null /* network */);
        }

        JobParameters params() {
            return mParams;
        }

        private boolean isCurrent() {
            return mApp.pending_jobs.get(mInfo.getId()) == mInfo;
        }

        private void post(long delayMillis) {
            mApp.pending_jobs.put(mInfo.getId(), mInfo);
            mHandler.postDelayed(this::start, delayMillis);
        }

        private void addWork(JobWorkItem work) {
            work.setWorkId(mNextWorkId++);
            mPendingWork.add(work);
        }

        /** What was handed out and not completed comes again, first. */
        private void takeWorkOf(Job old) {
            mPendingWork.addAll(old.mExecutingWork);
            mPendingWork.addAll(old.mPendingWork);
            mNextWorkId = old.mNextWorkId;
            old.mExecutingWork.clear();
            old.mPendingWork.clear();
        }

        private void start() {
            synchronized (mApp.pending_jobs) {
                if (mState != WAITING || !isCurrent()) {
                    return;
                }
                mState = RUNNING;
            }
            boolean started = false;
            try {
                String className = mInfo.getService().getClassName();
                Class<?> serviceClass = mApp.loadClass(className);
                if (JobService.class.isAssignableFrom(serviceClass)) {
                    mService = service(serviceClass.asSubclass(JobService.class));
                    boolean ongoing = mService.onStartJob(mParams);
                    started = true;
                    started(ongoing);
                } else {
                    started = bind();
                }
            } catch (ClassNotFoundException e) {
                throw ATLLoadedApp.unable("instantiate service " + mInfo.getService().getClassName(), e);
            } finally {
                if (!started) {
                    finish(false);
                }
            }
        }

        private JobService service(Class<? extends JobService> serviceClass) {
            JobService service = mApp.job_services.get(serviceClass);
            if (service == null) {
                String className = serviceClass.getName();
                service = mApp.newComponent(className, "service " + className, made -> (JobService) made);
                try {
                    service.atl_attach_base_context(new ContextImpl(mApp.createDefaultResources(), mApp, mApp,
                            mApp.pkg.applicationInfo.theme));
                    service.onCreate();
                } catch (Exception e) {
                    throw ATLLoadedApp.unable("create service " + className, e);
                }
                mApp.job_services.put(serviceClass, service);
            }
            return service;
        }

        private boolean bind() {
            return mApp.startOrBindService(new Intent().setComponent(mInfo.getService()), new ServiceConnection() {
                @Override
                public void onServiceConnected(ComponentName name, IBinder binder) {
                    if (!(binder instanceof JobServiceEngine.JobBinder)) {
                        Log.e(TAG, name.toShortString() + " doesn't answer a bind with a JobServiceEngine");
                        finish(false);
                        return;
                    }
                    synchronized (mApp.pending_jobs) {
                        if (mState != RUNNING) {
                            return;
                        }
                        mEngine = ((JobServiceEngine.JobBinder) binder).engine();
                    }
                    boolean ongoing = false;
                    try {
                        ongoing = mEngine.onStartJob(mParams);
                    } finally {
                        started(ongoing);
                    }
                }

                @Override
                public void onServiceDisconnected(ComponentName name) {
                }
            }, mApp) != null;
        }

        private void started(boolean ongoing) {
            if (!ongoing) {
                finish(false);
            }
        }

        /** Called under the lock, with the job no longer current. */
        private void stop() {
            if (mState == RUNNING) {
                mHandler.post(() -> {
                    synchronized (mApp.pending_jobs) {
                        if (mState != RUNNING) {
                            return;
                        }
                        mState = DONE;
                    }
                    mParams.setStopReason(JobParameters.REASON_CANCELED, "canceled");
                    if (mService != null) {
                        mService.onStopJob(mParams);
                    } else if (mEngine != null) {
                        mEngine.onStopJob(mParams);
                    }
                });
            }
        }

        void finish(boolean needsReschedule) {
            synchronized (mApp.pending_jobs) {
                if (mState != RUNNING) {
                    return;
                }
                mState = DONE;
                if (!isCurrent()) {
                    return;
                }
                mApp.pending_jobs.remove(mInfo.getId());
                if (needsReschedule) {
                    Job retry = new Job(mApp, mInfo);
                    retry.mFailures = mFailures + 1;
                    retry.mPeriodEnd = mPeriodEnd;
                    retry.takeWorkOf(this);
                    retry.post(backoff(mInfo, retry.mFailures));
                } else if (mInfo.isPeriodic()) {
                    long now = SystemClock.elapsedRealtime();
                    Job next = new Job(mApp, mInfo);
                    next.mPeriodEnd = Math.max(mPeriodEnd, now) + mInfo.getIntervalMillis();
                    next.post(Math.max(0, next.mPeriodEnd - mInfo.getFlexMillis() - now));
                }
            }
        }

        JobWorkItem dequeueWork() {
            synchronized (mApp.pending_jobs) {
                if (mState != RUNNING || !isCurrent()) {
                    return null;
                }
                if (!mPendingWork.isEmpty()) {
                    JobWorkItem work = mPendingWork.remove(0);
                    mExecutingWork.add(work);
                    work.bumpDeliveryCount();
                    return work;
                }
                if (mExecutingWork.isEmpty()) {
                    finish(false);
                }
                return null;
            }
        }

        /** True for an ended run too, as AOSP answers it. */
        boolean completeWork(int workId) {
            synchronized (mApp.pending_jobs) {
                if (mState != RUNNING || !isCurrent()) {
                    return true;
                }
                return mExecutingWork.removeIf(work -> work.getWorkId() == workId);
            }
        }
    }

    private static long backoff(JobInfo info, int failures) {
        long initial = info.getInitialBackoffMillis();
        long delay = info.getBackoffPolicy() == JobInfo.BACKOFF_POLICY_LINEAR
                ? initial * failures : (long) Math.scalb((float) initial, failures - 1);
        return Math.min(delay, JobInfo.MAX_BACKOFF_DELAY_MILLIS);
    }

    public int schedule(JobInfo job) {
        return schedule(job, null);
    }

    public int enqueue(JobInfo job, JobWorkItem work) {
        if (work == null) {
            throw new NullPointerException("work is null");
        }
        return schedule(job, work);
    }

    private int schedule(JobInfo info, JobWorkItem work) {
        checkService(info.getService());
        synchronized (mApp.pending_jobs) {
            Job old = job(info.getId());
            if (work != null && old != null && old.mInfo.equals(info)) {
                old.addWork(work);
                return RESULT_SUCCESS;
            }
            Job job = new Job(mApp, info);
            if (work != null) {
                if (old != null) {
                    job.takeWorkOf(old);
                }
                job.addWork(work);
            }
            cancel(info.getId());
            long delay = info.getMinLatencyMillis();
            if (info.isPeriodic()) {
                job.mPeriodEnd = SystemClock.elapsedRealtime() + info.getIntervalMillis();
                delay = info.getIntervalMillis() - info.getFlexMillis();
            }
            job.post(delay);
        }
        return RESULT_SUCCESS;
    }

    private Job job(int id) {
        JobInfo info = mApp.pending_jobs.get(id);
        return info != null ? info.run : null;
    }

    private void checkService(ComponentName service) {
        if (!service.getPackageName().equals(mApp.pkg.packageName)) {
            throw new IllegalArgumentException("uid " + mApp.pkg.applicationInfo.uid + " cannot schedule job in "
                    + service.getPackageName());
        }
        for (PackageParser.Service declared : mApp.pkg.services) {
            if (declared.className.equals(service.getClassName())) {
                return;
            }
        }
        throw new IllegalArgumentException("No such service " + service);
    }

    public void cancel(int jobId) {
        synchronized (mApp.pending_jobs) {
            Job job = job(jobId);
            if (job != null) {
                mApp.pending_jobs.remove(jobId);
                job.stop();
            }
        }
    }

    public void cancelAll() {
        synchronized (mApp.pending_jobs) {
            for (JobInfo info : getAllPendingJobs()) {
                cancel(info.getId());
            }
        }
    }

    public List<JobInfo> getAllPendingJobs() {
        return new ArrayList<>(mApp.pending_jobs.values());
    }

    public JobInfo getPendingJob(int jobId) {
        return mApp.pending_jobs.get(jobId);
    }
}
