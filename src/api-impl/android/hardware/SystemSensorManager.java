/*
 * Copyright (C) 2012 The Android Open Source Project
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
 * From core/java/android/hardware/SystemSensorManager.java at android-security-10.0.0_r75,
 * modified for ATL: one manager per app (ATLLoadedApp.sensorManager); the sensors are the device
 * slot's, and a queue's natives call the shared sensor service (src/shared/sensor_service.c),
 * whose events reach the queue's Looper as a drain Message; no dynamic sensors, data injection,
 * operation parameters or direct channels, as a device that has none; a one-shot sensor is
 * disabled from Java once it fired; the permission check of frameworks/native's
 * services/sensorservice/SensorService.cpp and SensorEventConnection.cpp, at the same tag, runs
 * here, at enable, per drain and at a flush.
 */

package android.hardware;

import android.annotation.UnsupportedAppUsage;
import android.atl.ATLLoadedApp;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.MemoryFile;
import android.util.Log;
import android.util.SparseArray;
import android.util.SparseBooleanArray;
import android.util.SparseIntArray;

import dalvik.system.CloseGuard;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Sensor manager implementation that communicates with the built-in
 * system sensors.
 *
 * @hide
 */
public class SystemSensorManager extends SensorManager {
    private static final int MIN_DIRECT_CHANNEL_BUFFER_SIZE = 104;
    private static final int MAX_LISTENER_COUNT = 128;
    // SensorService's answer to a direct channel on a device without direct report (-ENOMEM)
    private static final int NO_MEMORY = -12;
    private static final int BAD_VALUE = -22; // SensorService::enable's refusal (-EINVAL)

    // a sensor's access for the app: AOSP's yes and no, and ATL's withheld (registered, no events)
    private static final int ALLOWED = 0;
    private static final int WITHHELD = 1;
    private static final int REFUSED = 2;

    private static native boolean nativeGetSensorAtIndex(Sensor sensor, int index);

    // test hooks append sensors to the device slot's list, so it grows
    private final List<Sensor> mFullSensorsList = new CopyOnWriteArrayList<>();
    private final List<Sensor> mFullDynamicSensorsList = new ArrayList<>();

    private final Map<Integer, Sensor> mHandleToSensor = new ConcurrentHashMap<>();

    // Listener list
    private final HashMap<SensorEventListener, SensorEventQueue> mSensorListeners =
            new HashMap<SensorEventListener, SensorEventQueue>();
    private final HashMap<TriggerEventListener, TriggerEventQueue> mTriggerListeners =
            new HashMap<TriggerEventListener, TriggerEventQueue>();

    // Dynamic Sensor callbacks
    private HashMap<DynamicSensorCallback, Handler>
            mDynamicSensorCallbacks = new HashMap<>();

    private final int mTargetSdkLevel;
    private final ATLLoadedApp mApp;

    /** {@hide} */
    public SystemSensorManager(ATLLoadedApp app) {
        mApp = app;
        mTargetSdkLevel = app.pkg.applicationInfo.targetSdkVersion;
        getFullSensorList();
    }

    // null until the app's main thread prepares its Looper
    private Looper mainLooper() {
        return mApp.main_looper;
    }

    /** @hide */
    @Override
    protected List<Sensor> getFullSensorList() {
        synchronized (mFullSensorsList) {
            int known = mFullSensorsList.size();
            for (int index = known;; ++index) {
                Sensor sensor = new Sensor();
                if (!nativeGetSensorAtIndex(sensor, index)) break;
                mFullSensorsList.add(sensor);
                mHandleToSensor.put(sensor.getHandle(), sensor);
            }
            if (mFullSensorsList.size() != known) sensorListGrew();
        }
        return mFullSensorsList;
    }

    /* Copyright (C) 2010 The Android Open Source Project: SensorService::canAccessSensor. The app op
     * is ATL's: a legacy app's (targetSdk < 23) answer to its review, else allowed, as AOSP 10 leaves
     * it for the others. A legacy app is asked only after its onCreate here, so its op withholds
     * rather than refuses. */
    private int access(Sensor sensor) {
        String permission = sensor.getRequiredPermission();
        if (permission == null || permission.isEmpty()) return ALLOWED;
        boolean legacy = mTargetSdkLevel < Build.VERSION_CODES.M;
        boolean requested = mApp.pkg.requestedPermissions.contains(permission);
        boolean granted = mApp.checkPermission(permission) == PackageManager.PERMISSION_GRANTED;
        boolean held = legacy ? requested : granted;
        boolean opAllowed = !legacy || !requested || granted;
        int type = sensor.getType();
        // before Q the step sensors needed no permission
        boolean preQStep = (type == Sensor.TYPE_STEP_COUNTER || type == Sensor.TYPE_STEP_DETECTOR)
                && mTargetSdkLevel <= Build.VERSION_CODES.P;
        if (!held && !preQStep) return REFUSED;
        return opAllowed ? ALLOWED : WITHHELD;
    }

    /** @hide The app's permissions may have changed in this process: its sensors are checked again. */
    public void permissionsChanged() {
        synchronized (mSensorListeners) {
            for (SensorEventQueue queue : mSensorListeners.values()) queue.checkAccess();
        }
        synchronized (mTriggerListeners) {
            for (TriggerEventQueue queue : mTriggerListeners.values()) queue.checkAccess();
        }
    }

    /** @hide */
    @Override
    protected List<Sensor> getFullDynamicSensorList() {
        return mFullDynamicSensorsList;
    }

    /** @hide */
    @Override
    protected boolean registerListenerImpl(SensorEventListener listener, Sensor sensor,
            int delayUs, Handler handler, int maxBatchReportLatencyUs, int reservedFlags) {
        if (listener == null || sensor == null) {
            Log.e(TAG, "sensor or listener is null");
            return false;
        }
        // Trigger Sensors should use the requestTriggerSensor call.
        if (sensor.getReportingMode() == Sensor.REPORTING_MODE_ONE_SHOT) {
            Log.e(TAG, "Trigger Sensors should use the requestTriggerSensor.");
            return false;
        }
        if (maxBatchReportLatencyUs < 0 || delayUs < 0) {
            Log.e(TAG, "maxBatchReportLatencyUs and delayUs should be non-negative");
            return false;
        }
        if (mSensorListeners.size() >= MAX_LISTENER_COUNT) {
            throw new IllegalStateException("register failed, "
                + "the sensor listeners size has exceeded the maximum limit "
                + MAX_LISTENER_COUNT);
        }

        // Invariants to preserve:
        // - one Looper per SensorEventListener
        // - one Looper per SensorEventQueue
        // We map SensorEventListener to a SensorEventQueue, which holds the looper
        synchronized (mSensorListeners) {
            SensorEventQueue queue = mSensorListeners.get(listener);
            if (queue == null) {
                Looper looper = (handler != null) ? handler.getLooper() : mainLooper();
                final String fullClassName =
                        listener.getClass().getEnclosingClass() != null
                            ? listener.getClass().getEnclosingClass().getName()
                            : listener.getClass().getName();
                queue = new SensorEventQueue(listener, looper, this, fullClassName);
                if (!queue.addSensor(sensor, delayUs, maxBatchReportLatencyUs)) {
                    queue.dispose();
                    return false;
                }
                mSensorListeners.put(listener, queue);
                return true;
            } else {
                return queue.addSensor(sensor, delayUs, maxBatchReportLatencyUs);
            }
        }
    }

    /** @hide */
    @Override
    protected void unregisterListenerImpl(SensorEventListener listener, Sensor sensor) {
        // Trigger Sensors should use the cancelTriggerSensor call.
        if (sensor != null && sensor.getReportingMode() == Sensor.REPORTING_MODE_ONE_SHOT) {
            return;
        }

        synchronized (mSensorListeners) {
            SensorEventQueue queue = mSensorListeners.get(listener);
            if (queue != null) {
                boolean result;
                if (sensor == null) {
                    result = queue.removeAllSensors();
                } else {
                    result = queue.removeSensor(sensor, true);
                }
                if (result && !queue.hasSensors()) {
                    mSensorListeners.remove(listener);
                    queue.dispose();
                }
            }
        }
    }

    /** @hide */
    @Override
    protected boolean requestTriggerSensorImpl(TriggerEventListener listener, Sensor sensor) {
        if (sensor == null) throw new IllegalArgumentException("sensor cannot be null");

        if (listener == null) throw new IllegalArgumentException("listener cannot be null");

        if (sensor.getReportingMode() != Sensor.REPORTING_MODE_ONE_SHOT) return false;

        if (mTriggerListeners.size() >= MAX_LISTENER_COUNT) {
            throw new IllegalStateException("request failed, "
                    + "the trigger listeners size has exceeded the maximum limit "
                    + MAX_LISTENER_COUNT);
        }

        synchronized (mTriggerListeners) {
            TriggerEventQueue queue = mTriggerListeners.get(listener);
            if (queue == null) {
                final String fullClassName =
                        listener.getClass().getEnclosingClass() != null
                            ? listener.getClass().getEnclosingClass().getName()
                            : listener.getClass().getName();
                queue = new TriggerEventQueue(listener, mainLooper(), this, fullClassName);
                if (!queue.addSensor(sensor, 0, 0)) {
                    queue.dispose();
                    return false;
                }
                mTriggerListeners.put(listener, queue);
                return true;
            } else {
                return queue.addSensor(sensor, 0, 0);
            }
        }
    }

    /** @hide */
    @Override
    protected boolean cancelTriggerSensorImpl(TriggerEventListener listener, Sensor sensor,
            boolean disable) {
        if (sensor != null && sensor.getReportingMode() != Sensor.REPORTING_MODE_ONE_SHOT) {
            return false;
        }
        synchronized (mTriggerListeners) {
            TriggerEventQueue queue = mTriggerListeners.get(listener);
            if (queue != null) {
                boolean result;
                if (sensor == null) {
                    result = queue.removeAllSensors();
                } else {
                    result = queue.removeSensor(sensor, disable);
                }
                if (result && !queue.hasSensors()) {
                    mTriggerListeners.remove(listener);
                    queue.dispose();
                }
                return result;
            }
            return false;
        }
    }

    protected boolean flushImpl(SensorEventListener listener) {
        if (listener == null) throw new IllegalArgumentException("listener cannot be null");

        synchronized (mSensorListeners) {
            SensorEventQueue queue = mSensorListeners.get(listener);
            if (queue == null) {
                return false;
            } else {
                return (queue.flush() == 0);
            }
        }
    }

    protected boolean initDataInjectionImpl(boolean enable) {
        if (enable) {
            Log.e(TAG, "Data Injection mode not enabled");
            return false;
        }
        return true;
    }

    protected boolean injectSensorDataImpl(Sensor sensor, float[] values, int accuracy,
            long timestamp) {
        Log.e(TAG, "Data injection mode not activated before calling injectSensorData");
        return false;
    }

    protected void registerDynamicSensorCallbackImpl(
            DynamicSensorCallback callback, Handler handler) {
        if (callback == null) {
            throw new IllegalArgumentException("callback cannot be null");
        }
        synchronized (mDynamicSensorCallbacks) {
            if (!mDynamicSensorCallbacks.containsKey(callback))
                mDynamicSensorCallbacks.put(callback, handler);
        }
    }

    protected void unregisterDynamicSensorCallbackImpl(
            DynamicSensorCallback callback) {
        synchronized (mDynamicSensorCallbacks) {
            mDynamicSensorCallbacks.remove(callback);
        }
    }

    protected int configureDirectChannelImpl(
            SensorDirectChannel channel, Sensor sensor, int rate) {
        if (!channel.isOpen()) {
            throw new IllegalStateException("channel is closed");
        }

        if (rate < SensorDirectChannel.RATE_STOP
                || rate > SensorDirectChannel.RATE_VERY_FAST) {
            throw new IllegalArgumentException("rate parameter invalid");
        }

        if (sensor == null && rate != SensorDirectChannel.RATE_STOP) {
            // the stop all sensors case
            throw new IllegalArgumentException(
                    "when sensor is null, rate can only be DIRECT_RATE_STOP");
        }

        // no channel exists to configure: createDirectChannelImpl makes none
        return 0;
    }

    protected SensorDirectChannel createDirectChannelImpl(MemoryFile memoryFile) {
        if (memoryFile == null) {
            throw new NullPointerException("shared memory object cannot be null");
        }
        try {
            memoryFile.getFileDescriptor().getInt$();
        } catch (IOException e) {
            throw new IllegalArgumentException("MemoryFile object is not valid");
        }
        if (memoryFile.length() < MIN_DIRECT_CHANNEL_BUFFER_SIZE) {
            throw new IllegalArgumentException(
                    "Size of MemoryFile has to be greater than "
                    + MIN_DIRECT_CHANNEL_BUFFER_SIZE);
        }
        throw new UncheckedIOException(
                new IOException("create MemoryFile direct channel failed " + NO_MEMORY));
    }

    protected void destroyDirectChannelImpl(SensorDirectChannel channel) {
    }

    /*
     * BaseEventQueue is the communication channel with the sensor service,
     * SensorEventQueue, TriggerEventQueue are subclases and there is one-to-one mapping between
     * the queues and the listeners.
     */
    private abstract static class BaseEventQueue {
        private static native long nativeInitBaseEventQueue(ATLLoadedApp app,
                BaseEventQueue queue);
        private static native int nativeEnableSensor(long eventQ, int handle, int rateUs,
                int maxBatchReportLatencyUs, boolean withheld);
        private static native int nativeWithholdSensor(long eventQ, int handle, boolean withheld);
        private static native int nativeDisableSensor(long eventQ, int handle);
        private static native void nativeDestroySensorEventQueue(long eventQ);
        private static native int nativeFlushSensor(long eventQ);
        private static native int nativeTake(long eventQ, int[] handles, long[] timestamps,
                int[] accuracies, float[] values, boolean[] flushes);
        private static native void nativePostFailed(long eventQ);

        private static final int TAKE = 16; // events per nativeTake
        private static final int VALUES = 16; // per event, as AOSP's sensors_event_t

        private long mNativeSensorEventQueue; // under this queue's lock
        private final SparseBooleanArray mActiveSensors = new SparseBooleanArray();
        private final SparseBooleanArray mWithheld = new SparseBooleanArray(); // under this queue's lock
        private final SparseIntArray mDrainAccess = new SparseIntArray(); // on the Looper's thread
        protected final SparseIntArray mSensorAccuracies = new SparseIntArray();
        private final CloseGuard mCloseGuard = CloseGuard.get();
        protected final SystemSensorManager mManager;

        private final Handler mHandler;
        private final Runnable mDrain = new Runnable() {
            @Override
            public void run() {
                drain();
            }
        };
        // nativeTake's, on the Looper's thread
        private final int[] mHandles = new int[TAKE];
        private final long[] mTimestamps = new long[TAKE];
        private final int[] mAccuracies = new int[TAKE];
        private final float[] mValues = new float[TAKE * VALUES];
        private final boolean[] mFlushes = new boolean[TAKE];
        private final float[] mScratch = new float[VALUES];

        BaseEventQueue(Looper looper, SystemSensorManager manager) {
            mHandler = new Handler(looper);
            mManager = manager;
            mNativeSensorEventQueue = nativeInitBaseEventQueue(manager.mApp, this);
            mCloseGuard.open("dispose");
        }

        public void dispose() {
            dispose(false);
        }

        public boolean addSensor(
                Sensor sensor, int delayUs, int maxBatchReportLatencyUs) {
            // Check if already present.
            int handle = sensor.getHandle();
            if (mActiveSensors.get(handle)) return false;

            // Get ready to receive events before calling enable.
            mActiveSensors.put(handle, true);
            addSensorEvent(sensor);
            if (enableSensor(sensor, delayUs, maxBatchReportLatencyUs) != 0) {
                // Try continuous mode if batching fails.
                if (maxBatchReportLatencyUs == 0
                        || maxBatchReportLatencyUs > 0 && enableSensor(sensor, delayUs, 0) != 0) {
                    removeSensor(sensor, false);
                    return false;
                }
            }
            return true;
        }

        public boolean removeAllSensors() {
            for (int i = 0; i < mActiveSensors.size(); i++) {
                if (mActiveSensors.valueAt(i) == true) {
                    int handle = mActiveSensors.keyAt(i);
                    Sensor sensor = mManager.mHandleToSensor.get(handle);
                    if (sensor != null) {
                        disableSensor(sensor);
                        mActiveSensors.put(handle, false);
                        removeSensorEvent(sensor);
                    } else {
                        // sensor just disconnected -- just ignore.
                    }
                }
            }
            return true;
        }

        public boolean removeSensor(Sensor sensor, boolean disable) {
            final int handle = sensor.getHandle();
            if (mActiveSensors.get(handle)) {
                if (disable) disableSensor(sensor);
                mActiveSensors.put(sensor.getHandle(), false);
                removeSensorEvent(sensor);
                return true;
            }
            return false;
        }

        public synchronized int flush() {
            if (mNativeSensorEventQueue == 0) throw new NullPointerException();
            checkAccess(); // SensorService::flushSensor checks access at the flush
            return nativeFlushSensor(mNativeSensorEventQueue);
        }

        public boolean hasSensors() {
            // no more sensors are set
            return mActiveSensors.indexOfValue(true) >= 0;
        }

        @Override
        protected void finalize() throws Throwable {
            try {
                dispose(true);
            } finally {
                super.finalize();
            }
        }

        private synchronized void dispose(boolean finalized) {
            if (mCloseGuard != null) {
                if (finalized) {
                    mCloseGuard.warnIfOpen();
                }
                mCloseGuard.close();
            }
            if (mNativeSensorEventQueue != 0) {
                nativeDestroySensorEventQueue(mNativeSensorEventQueue);
                mNativeSensorEventQueue = 0;
            }
        }

        private synchronized int enableSensor(
                Sensor sensor, int rateUs, int maxBatchReportLatencyUs) {
            if (mNativeSensorEventQueue == 0) throw new NullPointerException();
            if (sensor == null) throw new NullPointerException();
            int access = mManager.access(sensor);
            if (access == REFUSED) {
                Log.e("SensorService", "Tried enabling a sensor (" + sensor.getName()
                        + ") without holding its required permission: "
                        + sensor.getRequiredPermission());
                return BAD_VALUE;
            }
            int result = nativeEnableSensor(mNativeSensorEventQueue, sensor.getHandle(), rateUs,
                    maxBatchReportLatencyUs, access == WITHHELD);
            if (result == 0) mWithheld.put(sensor.getHandle(), access == WITHHELD);
            return result;
        }

        // under this queue's lock
        private void withhold(int handle, boolean withheld) {
            if (mNativeSensorEventQueue != 0 && mWithheld.get(handle) != withheld
                    && nativeWithholdSensor(mNativeSensorEventQueue, handle, withheld) == 0) {
                mWithheld.put(handle, withheld);
            }
        }

        // under the manager's listener lock, which add and remove hold
        synchronized void checkAccess() {
            for (int i = 0; i < mActiveSensors.size(); i++) {
                Sensor sensor = mManager.mHandleToSensor.get(mActiveSensors.keyAt(i));
                if (mActiveSensors.valueAt(i) && sensor != null)
                    withhold(sensor.getHandle(), mManager.access(sensor) != ALLOWED);
            }
        }

        /* Copyright (C) 2010 The Android Open Source Project: SensorEventConnection's
         * noteOpIfRequired, once per taken batch and sensor; it also checks the permission, as a revoke
         * here ends no app. A sensor found without access is withheld. */
        private boolean deliverable(int handle) {
            Sensor sensor = mManager.mHandleToSensor.get(handle);
            if (sensor == null || sensor.getRequiredPermission() == null
                    || sensor.getRequiredPermission().isEmpty()) {
                return true;
            }
            int access = mDrainAccess.get(handle, -1);
            if (access < 0) {
                // under the lock, so a checkAccess after a grant comes after it
                synchronized (this) {
                    access = mManager.access(sensor);
                    if (access != ALLOWED) withhold(handle, true);
                }
                mDrainAccess.put(handle, access);
            }
            return access == ALLOWED;
        }

        private synchronized int disableSensor(Sensor sensor) {
            if (mNativeSensorEventQueue == 0) throw new NullPointerException();
            if (sensor == null) throw new NullPointerException();
            return nativeDisableSensor(mNativeSensorEventQueue, sensor.getHandle());
        }

        // Called from native code, on the device slot's delivery thread: events wait.
        @SuppressWarnings("unused")
        private void post() {
            if (!mHandler.post(mDrain)) {
                synchronized (this) {
                    if (mNativeSensorEventQueue != 0) nativePostFailed(mNativeSensorEventQueue);
                }
            }
        }

        // The listeners run outside this queue's lock: they may unregister, which disposes it.
        private void drain() {
            for (;;) {
                mDrainAccess.clear();
                int n;
                synchronized (this) {
                    if (mNativeSensorEventQueue == 0) return;
                    n = nativeTake(mNativeSensorEventQueue, mHandles, mTimestamps, mAccuracies,
                            mValues, mFlushes);
                }
                if (n == 0) return;
                for (int i = 0; i < n; i++) {
                    if (mFlushes[i]) {
                        dispatchFlushCompleteEvent(mHandles[i]);
                    } else if (deliverable(mHandles[i])) {
                        System.arraycopy(mValues, i * VALUES, mScratch, 0, VALUES);
                        dispatchSensorEvent(mHandles[i], mScratch, mAccuracies[i],
                                mTimestamps[i]);
                    }
                }
            }
        }

        @UnsupportedAppUsage
        protected abstract void dispatchSensorEvent(int handle, float[] values, int accuracy,
                long timestamp);
        @UnsupportedAppUsage
        protected abstract void dispatchFlushCompleteEvent(int handle);

        @UnsupportedAppUsage
        protected void dispatchAdditionalInfoEvent(
                int handle, int type, int serial, float[] floatValues, int[] intValues) {
            // default implementation is do nothing
        }

        protected abstract void addSensorEvent(Sensor sensor);
        protected abstract void removeSensorEvent(Sensor sensor);
    }

    static final class SensorEventQueue extends BaseEventQueue {
        private final SensorEventListener mListener;
        private final SparseArray<SensorEvent> mSensorsEvents = new SparseArray<SensorEvent>();

        public SensorEventQueue(SensorEventListener listener, Looper looper,
                SystemSensorManager manager, String packageName) {
            super(looper, manager);
            mListener = listener;
        }

        @Override
        public void addSensorEvent(Sensor sensor) {
            SensorEvent t = new SensorEvent(Sensor.getMaxLengthValuesArray(sensor,
                    mManager.mTargetSdkLevel));
            synchronized (mSensorsEvents) {
                mSensorsEvents.put(sensor.getHandle(), t);
            }
        }

        @Override
        public void removeSensorEvent(Sensor sensor) {
            synchronized (mSensorsEvents) {
                mSensorsEvents.delete(sensor.getHandle());
            }
        }

        // Called from drain.
        @SuppressWarnings("unused")
        @Override
        protected void dispatchSensorEvent(int handle, float[] values, int inAccuracy,
                long timestamp) {
            final Sensor sensor = mManager.mHandleToSensor.get(handle);
            if (sensor == null) {
                // sensor disconnected
                return;
            }

            SensorEvent t = null;
            synchronized (mSensorsEvents) {
                t = mSensorsEvents.get(handle);
            }

            if (t == null) {
                // This may happen if the client has unregistered and there are pending events in
                // the queue waiting to be delivered. Ignore.
                return;
            }
            // Copy from the values array.
            System.arraycopy(values, 0, t.values, 0, t.values.length);
            t.timestamp = timestamp;
            t.accuracy = inAccuracy;
            t.sensor = sensor;

            // call onAccuracyChanged() only if the value changes
            final int accuracy = mSensorAccuracies.get(handle);
            if ((t.accuracy >= 0) && (accuracy != t.accuracy)) {
                mSensorAccuracies.put(handle, t.accuracy);
                mListener.onAccuracyChanged(t.sensor, t.accuracy);
            }
            mListener.onSensorChanged(t);
        }

        // Called from drain.
        @SuppressWarnings("unused")
        @Override
        protected void dispatchFlushCompleteEvent(int handle) {
            if (mListener instanceof SensorEventListener2) {
                final Sensor sensor = mManager.mHandleToSensor.get(handle);
                if (sensor == null) {
                    // sensor disconnected
                    return;
                }
                ((SensorEventListener2) mListener).onFlushCompleted(sensor);
            }
            return;
        }

        // Called from drain.
        @SuppressWarnings("unused")
        @Override
        protected void dispatchAdditionalInfoEvent(
                int handle, int type, int serial, float[] floatValues, int[] intValues) {
            if (mListener instanceof SensorEventCallback) {
                final Sensor sensor = mManager.mHandleToSensor.get(handle);
                if (sensor == null) {
                    // sensor disconnected
                    return;
                }
                SensorAdditionalInfo info =
                        new SensorAdditionalInfo(sensor, type, serial, intValues, floatValues);
                ((SensorEventCallback) mListener).onSensorAdditionalInfo(info);
            }
        }
    }

    static final class TriggerEventQueue extends BaseEventQueue {
        private final TriggerEventListener mListener;
        private final SparseArray<TriggerEvent> mTriggerEvents = new SparseArray<TriggerEvent>();

        public TriggerEventQueue(TriggerEventListener listener, Looper looper,
                SystemSensorManager manager, String packageName) {
            super(looper, manager);
            mListener = listener;
        }

        @Override
        public void addSensorEvent(Sensor sensor) {
            TriggerEvent t = new TriggerEvent(Sensor.getMaxLengthValuesArray(sensor,
                    mManager.mTargetSdkLevel));
            synchronized (mTriggerEvents) {
                mTriggerEvents.put(sensor.getHandle(), t);
            }
        }

        @Override
        public void removeSensorEvent(Sensor sensor) {
            synchronized (mTriggerEvents) {
                mTriggerEvents.delete(sensor.getHandle());
            }
        }

        // Called from drain.
        @SuppressWarnings("unused")
        @Override
        protected void dispatchSensorEvent(int handle, float[] values, int accuracy,
                long timestamp) {
            final Sensor sensor = mManager.mHandleToSensor.get(handle);
            if (sensor == null) {
                // sensor disconnected
                return;
            }
            TriggerEvent t = null;
            synchronized (mTriggerEvents) {
                t = mTriggerEvents.get(handle);
            }
            if (t == null) {
                Log.e(TAG, "Error: Trigger Event is null for Sensor: " + sensor);
                return;
            }

            // Copy from the values array.
            System.arraycopy(values, 0, t.values, 0, t.values.length);
            t.timestamp = timestamp;
            t.sensor = sensor;

            // ATL: the sensor service doesn't auto-disable a one-shot sensor, so this disables it
            mManager.cancelTriggerSensorImpl(mListener, sensor, true);

            mListener.onTrigger(t);
        }

        @SuppressWarnings("unused")
        protected void dispatchFlushCompleteEvent(int handle) {
        }
    }

    protected boolean setOperationParameterImpl(SensorAdditionalInfo parameter) {
        return false;
    }
}
