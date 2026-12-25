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
 * The API of core/java/android/app/AlarmManager.java at android-11.0.0_r48.
 */

package android.app;

import android.atl.ATLLoadedApp;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.SystemClock;

import android.util.Log;
import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

/**
 * An alarm is a post on the main looper of the context's app: it ends with the app, and it wakes no
 * device.
 */
public class AlarmManager {
    public static final int RTC_WAKEUP = 0;
    public static final int RTC = 1;
    public static final int ELAPSED_REALTIME_WAKEUP = 2;
    public static final int ELAPSED_REALTIME = 3;

    public static final String ACTION_NEXT_ALARM_CLOCK_CHANGED =
            "android.app.action.NEXT_ALARM_CLOCK_CHANGED";
    public static final String ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED =
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED";

    public static final long INTERVAL_FIFTEEN_MINUTES = 15 * 60 * 1000;
    public static final long INTERVAL_HALF_HOUR = 2 * INTERVAL_FIFTEEN_MINUTES;
    public static final long INTERVAL_HOUR = 2 * INTERVAL_HALF_HOUR;
    public static final long INTERVAL_HALF_DAY = 12 * INTERVAL_HOUR;
    public static final long INTERVAL_DAY = 2 * INTERVAL_HALF_DAY;

    private static final String TAG = "AlarmManager";
    /**
     * A Handler's clock stops while the device sleeps and the wall clock can be set, so a long wait
     * looks at the alarm's own clock this often.
     */
    private static final long MAX_WAIT_MILLIS = 60 * 1000;

    /**
     * One for each app: cancel() reaches the alarms that another AlarmManager of the app set. A
     * waiting alarm holds its handler, which reaches the app.
     */
    private static final WeakHashMap<ATLLoadedApp, WeakReference<Handler>> sHandlers = new WeakHashMap<>();

    private final Context mContext;

    public interface OnAlarmListener {
        void onAlarm();
    }

    /** @hide */
    public AlarmManager(Context context) {
        mContext = context;
    }

    private Handler handler() {
        ATLLoadedApp app = mContext.atl_process_app();
        synchronized (sHandlers) {
            WeakReference<Handler> held = sHandlers.get(app);
            Handler handler = held != null ? held.get() : null;
            if (handler == null) {
                handler = new Handler(app.main_looper);
                sHandlers.put(app, new WeakReference<>(handler));
            }
            return handler;
        }
    }

    /** The operation or the listener is the token its posts are removed by. */
    private static final class Alarm implements Runnable {
        final Handler handler;
        final int type;
        final long interval;
        final PendingIntent operation;
        final OnAlarmListener listener;
        final Looper listenerLooper;
        long trigger;

        Alarm(Handler handler, int type, long trigger, long interval, PendingIntent operation,
                OnAlarmListener listener, Looper listenerLooper) {
            this.handler = handler;
            this.type = type;
            this.trigger = trigger;
            this.interval = interval;
            this.operation = operation;
            this.listener = listener;
            this.listenerLooper = listenerLooper;
        }

        private long now() {
            return type == RTC || type == RTC_WAKEUP
                    ? System.currentTimeMillis() : SystemClock.elapsedRealtime();
        }

        void post() {
            long wait = Math.min(Math.max(trigger - now(), 0), MAX_WAIT_MILLIS);
            handler.postDelayed(this, operation != null ? operation : listener, wait);
        }

        @Override
        public void run() {
            long late = now() - trigger;
            if (late < 0) {
                post();
                return;
            }
            if (listener != null) {
                if (listenerLooper == null || listenerLooper == Looper.myLooper()) {
                    listener.onAlarm();
                } else {
                    new Handler(listenerLooper).post(listener::onAlarm);
                }
                return;
            }
            long count = 1;
            if (interval > 0) {
                count += late / interval;
                trigger += count * interval;
                // Before the send, so that what it starts can cancel the alarm.
                post();
            }
            try {
                operation.send(null, 0, new Intent().putExtra(Intent.EXTRA_ALARM_COUNT, (int) count));
            } catch (PendingIntent.CanceledException e) {
                handler.removeCallbacksAndMessages(operation);
            }
        }
    }

    /** Replaces the alarm that has the same operation. */
    private void setImpl(int type, long triggerAtMillis, long intervalMillis,
            PendingIntent operation) {
        if (operation == null) {
            return;
        }
        Handler handler = handler();
        handler.removeCallbacksAndMessages(operation);
        new Alarm(handler, type, triggerAtMillis, intervalMillis, operation, null, null).post();
    }

    private void setImpl(int type, long triggerAtMillis, OnAlarmListener listener,
            Handler targetHandler) {
        if (listener == null) {
            return;
        }
        Handler handler = handler();
        handler.removeCallbacksAndMessages(listener);
        new Alarm(handler, type, triggerAtMillis, 0, null, listener,
                targetHandler != null ? targetHandler.getLooper() : null).post();
    }

    public void set(int type, long triggerAtMillis, PendingIntent operation) {
        setImpl(type, triggerAtMillis, 0, operation);
    }

    public void set(int type, long triggerAtMillis, String tag, OnAlarmListener listener,
            Handler targetHandler) {
        setImpl(type, triggerAtMillis, listener, targetHandler);
    }

    public void setRepeating(int type, long triggerAtMillis, long intervalMillis,
            PendingIntent operation) {
        setImpl(type, triggerAtMillis, intervalMillis, operation);
    }

    public void setInexactRepeating(int type, long triggerAtMillis, long intervalMillis,
            PendingIntent operation) {
        setImpl(type, triggerAtMillis, intervalMillis, operation);
    }

    public void setWindow(int type, long windowStartMillis, long windowLengthMillis,
            PendingIntent operation) {
        setImpl(type, windowStartMillis, 0, operation);
    }

    public void setWindow(int type, long windowStartMillis, long windowLengthMillis, String tag,
            OnAlarmListener listener, Handler targetHandler) {
        setImpl(type, windowStartMillis, listener, targetHandler);
    }

    public void setExact(int type, long triggerAtMillis, PendingIntent operation) {
        setImpl(type, triggerAtMillis, 0, operation);
    }

    public void setExact(int type, long triggerAtMillis, String tag, OnAlarmListener listener,
            Handler targetHandler) {
        setImpl(type, triggerAtMillis, listener, targetHandler);
    }

    public void setAndAllowWhileIdle(int type, long triggerAtMillis, PendingIntent operation) {
        setImpl(type, triggerAtMillis, 0, operation);
    }

    public void setExactAndAllowWhileIdle(int type, long triggerAtMillis, PendingIntent operation) {
        setImpl(type, triggerAtMillis, 0, operation);
    }

    public void setAlarmClock(AlarmClockInfo info, PendingIntent operation) {
        setImpl(RTC_WAKEUP, info.getTriggerTime(), 0, operation);
    }

    public boolean canScheduleExactAlarms() {
        return true;
    }

    public void cancel(PendingIntent operation) {
        if (operation == null) {
            if (mContext.getApplicationInfo().targetSdkVersion >= Build.VERSION_CODES.N) {
                throw new NullPointerException("cancel() called with a null PendingIntent");
            }
            Log.e(TAG, "cancel() called with a null PendingIntent");
            return;
        }
        handler().removeCallbacksAndMessages(operation);
    }

    public void cancel(OnAlarmListener listener) {
        if (listener == null) {
            throw new NullPointerException("cancel() called with a null OnAlarmListener");
        }
        handler().removeCallbacksAndMessages(listener);
    }

    public void setTime(long millis) {
        throw new SecurityException("setTime needs android.permission.SET_TIME");
    }

    public void setTimeZone(String timeZone) {
        throw new SecurityException("setTimeZone needs android.permission.SET_TIME_ZONE");
    }

    public static final class AlarmClockInfo implements Parcelable {
        private final long mTriggerTime;
        private final PendingIntent mShowIntent;

        public AlarmClockInfo(long triggerTime, PendingIntent showIntent) {
            mTriggerTime = triggerTime;
            mShowIntent = showIntent;
        }

        AlarmClockInfo(Parcel in) {
            mTriggerTime = in.readLong();
            mShowIntent = PendingIntent.readPendingIntentOrNullFromParcel(in);
        }

        public long getTriggerTime() {
            return mTriggerTime;
        }

        public PendingIntent getShowIntent() {
            return mShowIntent;
        }

        @Override
        public int describeContents() {
            return 0;
        }

        @Override
        public void writeToParcel(Parcel dest, int flags) {
            dest.writeLong(mTriggerTime);
            PendingIntent.writePendingIntentOrNullToParcel(mShowIntent, dest);
        }

        public static final Creator<AlarmClockInfo> CREATOR = new Creator<AlarmClockInfo>() {
            @Override
            public AlarmClockInfo createFromParcel(Parcel in) {
                return new AlarmClockInfo(in);
            }

            @Override
            public AlarmClockInfo[] newArray(int size) {
                return new AlarmClockInfo[size];
            }
        };
    }
}
