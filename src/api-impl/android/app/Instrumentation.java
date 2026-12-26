/*
 * Portions Copyright (C) 2006 The Android Open Source Project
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
 * The API and the waits of core/java/android/app/Instrumentation.java at android-17.0.0_r2.
 */

package android.app;

import android.atl.ATLLoadedApp;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageParser;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.MessageQueue;
import android.os.SystemClock;
import android.view.ATLInput;
import android.view.InputDevice;
import android.view.KeyEvent;

import java.io.File;
import java.nio.charset.StandardCharsets;

import dalvik.system.BaseDexClassLoader;

/**
 * Runs in the app it tests and does the work of `am instrument -r` too: it prints what that prints,
 * each line behind the app's package, because apps in one VM share stdout.
 */
public class Instrumentation {
    public static final String REPORT_KEY_IDENTIFIER = "id";
    public static final String REPORT_KEY_STREAMRESULT = "stream";
    private static final String RUNNER_ABORTED = "Test run aborted due to unexpected exception: ";

    private static boolean sReporterInstalled; // guarded by the class

    private ATLLoadedApp mApp;
    private String mTargetPackage;
    private Handler mMainHandler;
    private Thread mRunner;

    public Instrumentation() {
    }

    /** From C, on the main thread of an app whose Application has started. */
    private static Instrumentation create(ATLLoadedApp app, String className, Intent intent) throws Exception {
        app.instrumented = true;
        installReporter();
        Instrumentation instrumentation = null;
        try {
            String target = targetPackage(app, className);
            if (!target.equals(app.pkg.packageName)) {
                addPackage(app, target);
            }
            instrumentation = (Instrumentation) app.loadClass(className).getConstructor().newInstance();
            instrumentation.mApp = app;
            instrumentation.mTargetPackage = target;
            instrumentation.mMainHandler = new Handler(app.main_looper);
            instrumentation.onCreate(intent != null ? intent.getExtras() : null);
        } catch (Exception e) {
            if (instrumentation == null || !instrumentation.onException(null, e)) {
                abort(app, e);
            }
        }
        return instrumentation;
    }

    /** The app's own package when its manifest doesn't declare the class. */
    private static String targetPackage(ATLLoadedApp app, String className) {
        for (PackageParser.Instrumentation declared : app.pkg.instrumentation) {
            if (className.equals(declared.className) && declared.info.targetPackage != null) {
                return declared.info.targetPackage;
            }
        }
        return app.pkg.packageName;
    }

    private static void addPackage(ATLLoadedApp app, String packageName) throws Exception {
        ApplicationInfo info = app.getPackageManager().getApplicationInfo(packageName, 0);
        String classPath = ATLLoadedApp.classPath(info);
        ((BaseDexClassLoader) app.classLoader()).addDexPath(classPath);
        for (String apk : classPath.split(File.pathSeparator)) {
            app.default_resources.getAssets().addAssetPath(apk);
        }
    }

    private static synchronized void installReporter() {
        if (sReporterInstalled) {
            return;
        }
        sReporterInstalled = true;
        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, e) -> {
            ATLLoadedApp app = ATLLoadedApp.ofCurrentThread();
            if (app != null && app.instrumented) {
                abort(app, e);
            } else if (previous != null) {
                previous.uncaughtException(thread, e);
            }
        });
    }

    private static void abort(ATLLoadedApp app, Throwable e) {
        e.printStackTrace();
        Bundle results = new Bundle();
        results.putString("shortMsg", e.getClass().getName());
        results.putString("longMsg", String.valueOf(e.getMessage()));
        print(app, "RESULT", results, "CODE", Activity.RESULT_CANCELED);
        Runtime.getRuntime().halt(1);
    }

    /** In one write, so that no other thread's line gets into the block. */
    private static void print(ATLLoadedApp app, String kind, Bundle values, String codeKind, int code) {
        StringBuilder text = new StringBuilder();
        if (values != null) {
            for (String key : values.keySet()) {
                text.append("INSTRUMENTATION_").append(kind).append(": ").append(key).append('=')
                        .append(values.get(key)).append('\n');
            }
        }
        text.append("INSTRUMENTATION_").append(codeKind).append(": ").append(code);
        String prefix = "[" + app.pkg.packageName + "] ";
        byte[] bytes = (prefix + text.toString().replace("\n", "\n" + prefix) + "\n").getBytes(StandardCharsets.UTF_8);
        synchronized (System.out) {
            System.out.write(bytes, 0, bytes.length);
            System.out.flush();
        }
    }

    public void onCreate(Bundle arguments) {
    }

    public void start() {
        if (mRunner != null) {
            throw new RuntimeException("Instrumentation already started");
        }
        // in the app's group: that is how a thread finds its app
        mRunner = new Thread(mApp.group, this::onStart, "Instr: " + getClass().getName());
        mRunner.start();
    }

    public void onStart() {
    }

    /** Asked about a failed {@link #onCreate} only. */
    public boolean onException(Object obj, Throwable e) {
        return false;
    }

    public void sendStatus(int resultCode, Bundle results) {
        print(mApp, "STATUS", results, "STATUS_CODE", resultCode);
    }

    /** The runner reports its own abort as RESULT_OK, with the exception in the stream only. */
    private static void nameAbort(Bundle results) {
        String stream = results != null ? results.getString(REPORT_KEY_STREAMRESULT) : null;
        int start = stream != null ? stream.indexOf(RUNNER_ABORTED) : -1;
        if (start < 0 || results.containsKey("shortMsg")) {
            return;
        }
        String report = stream.substring(start);
        System.err.println(report);
        int stack = report.indexOf("\n\tat ");
        results.putString("shortMsg", (stack >= 0 ? report.substring(0, stack) : report).trim().replace('\n', ' '));
    }

    /** Ends the app; the VM and its other apps go on. */
    public void finish(int resultCode, Bundle results) {
        nameAbort(results);
        print(mApp, "RESULT", results, "CODE", resultCode);
        mApp.end();
    }

    public void setAutomaticPerformanceSnapshots() {
        throw new UnsupportedOperationException("no PerformanceCollector");
    }

    public Context getContext() {
        return mApp.getApplication();
    }

    public Context getTargetContext() {
        return mApp.getApplication();
    }

    public ComponentName getComponentName() {
        return new ComponentName(mApp.pkg.packageName, getClass().getName());
    }

    public String getProcessName() {
        return mApp.pkg.applicationInfo.processName;
    }

    public void setInTouchMode(boolean inTouch) {
        ATLInput.setInTouchMode(mApp, inTouch);
    }

    public void waitForIdle(Runnable recipient) {
        mApp.main_looper.getQueue().addIdleHandler(new Idler(recipient));
        mMainHandler.post(new EmptyRunnable());
    }

    public void waitForIdleSync() {
        validateNotAppThread();
        Idler idler = new Idler(null);
        mApp.main_looper.getQueue().addIdleHandler(idler);
        mMainHandler.post(new EmptyRunnable());
        idler.waitForIdle();
    }

    public void runOnMainSync(Runnable runner) {
        validateNotAppThread();
        SyncRunnable sr = new SyncRunnable(runner);
        mMainHandler.post(sr);
        sr.waitForComplete();
    }

    public Activity startActivitySync(Intent intent) {
        return startActivitySync(intent, null /* options */);
    }

    public Activity startActivitySync(Intent intent, Bundle options) {
        validateNotAppThread();

        Intent start = new Intent(intent);
        ComponentName component = start.resolveActivity(mApp.getPackageManager());
        if (component == null) {
            throw new RuntimeException("Unable to resolve activity for: " + start);
        }
        String ownPackage = mApp.pkg.packageName;
        String activityPackage = component.getPackageName();
        if (!activityPackage.equals(ownPackage) && !activityPackage.equals(mTargetPackage)) {
            throw new RuntimeException("Intent in process " + ownPackage + " resolved to different process "
                    + activityPackage + ": " + start);
        }
        start.setComponent(component);

        ActivityStart startOnMain = new ActivityStart(component, start);
        runOnMainSync(startOnMain);
        if (startOnMain.mFailure != null) {
            throw startOnMain.mFailure;
        }
        waitForIdleSync();
        return startOnMain.mActivity;
    }

    private final class ActivityStart implements Runnable {
        private final ComponentName mComponent;
        private final Intent mIntent;
        Activity mActivity;
        RuntimeException mFailure;

        ActivityStart(ComponentName component, Intent intent) {
            mComponent = component;
            mIntent = intent;
        }

        @Override
        public void run() {
            try {
                mActivity = Activity.internalCreateActivity(mApp, mApp, mComponent.getClassName(),
                        mApp.getNativeWindow(), mIntent);
            } catch (Exception e) {
                mFailure = new RuntimeException("Unable to start activity ComponentInfo{"
                        + mComponent.flattenToShortString() + "}: " + e, e);
                return;
            }
            Activity.nativeStartActivity(mActivity);
        }
    }

    public void sendStringSync(String text) {
        if (text == null) {
            return;
        }
        KeyEvent[] events = android.view.KeyCharacterMap.load(android.view.KeyCharacterMap.VIRTUAL_KEYBOARD)
                .getEvents(text.toCharArray());
        if (events != null) {
            for (KeyEvent event : events) {
                sendKeySync(KeyEvent.changeTimeRepeat(event, SystemClock.uptimeMillis(), 0));
            }
        }
    }

    public void sendKeySync(KeyEvent event) {
        validateNotAppThread();

        long downTime = event.getDownTime();
        long eventTime = event.getEventTime();
        int source = event.getSource();
        if (source == InputDevice.SOURCE_UNKNOWN) {
            source = InputDevice.SOURCE_KEYBOARD;
        }
        if (eventTime == 0) {
            eventTime = SystemClock.uptimeMillis();
        }
        if (downTime == 0) {
            downTime = eventTime;
        }
        KeyEvent newEvent = new KeyEvent(downTime, eventTime, event.getAction(), event.getKeyCode(),
                event.getRepeatCount(), event.getMetaState(), event.getDeviceId(), event.getScanCode(),
                event.getFlags() | KeyEvent.FLAG_FROM_SYSTEM, source);
        runOnMainSync(() -> {
            Activity focused = mApp.focused_activity;
            if (focused != null) {
                ATLInput.dispatchKeyFromIme(focused.getWindow().getDecorView(), newEvent);
            }
        });
    }

    public void sendKeyDownUpSync(int keyCode) {
        long downtime = SystemClock.uptimeMillis();
        sendKeySync(new KeyEvent(downtime, downtime, KeyEvent.ACTION_DOWN, keyCode, 0 /*repeat*/));
        sendKeySync(new KeyEvent(downtime, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, keyCode,
                0 /*repeat*/));
    }

    public void sendCharacterSync(int keyCode) {
        sendKeyDownUpSync(keyCode);
    }

    /** The one the context's app already has. */
    public static Application newApplication(Class<?> clazz, Context context)
            throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        return context.atl_process_app().getApplication();
    }

    public void callApplicationOnCreate(Application app) {
        app.onCreate();
    }

    /**
     * Made on the main thread: the app's fields may make a Handler. The Activity has its app's
     * Application, no parent and no earlier instance, whatever is passed.
     */
    public Activity newActivity(Class<?> clazz, Context context, IBinder token, Application application,
            Intent intent, ActivityInfo info, CharSequence title, Activity parent, String id,
            Object lastNonConfigurationInstance) throws InstantiationException, IllegalAccessException {
        ActivityMaker maker = new ActivityMaker(clazz, context, intent, title);
        if (Looper.myLooper() == mApp.main_looper) {
            maker.run();
        } else {
            runOnMainSync(maker);
        }
        if (maker.mFailure instanceof InstantiationException) {
            throw (InstantiationException) maker.mFailure;
        }
        if (maker.mFailure instanceof IllegalAccessException) {
            throw (IllegalAccessException) maker.mFailure;
        }
        if (maker.mFailure != null) {
            throw (RuntimeException) maker.mFailure;
        }
        return maker.mActivity;
    }

    private final class ActivityMaker implements Runnable {
        private final Class<?> mClass;
        private final Context mContext;
        private final Intent mIntent;
        private final CharSequence mTitle;
        Activity mActivity;
        Exception mFailure;

        ActivityMaker(Class<?> clazz, Context context, Intent intent, CharSequence title) {
            mClass = clazz;
            mContext = context;
            mIntent = intent;
            mTitle = title;
        }

        @Override
        public void run() {
            try {
                Activity activity = (Activity) mClass.newInstance();
                activity.intent = mIntent;
                activity.atl_attach_base_context(mContext);
                activity.getWindow().set_native_window(mApp.getNativeWindow());
                activity.atlAttachTitle(mTitle);
                mActivity = activity;
            } catch (InstantiationException | IllegalAccessException | RuntimeException e) {
                mFailure = e;
            }
        }
    }

    public void callActivityOnCreate(Activity activity, Bundle icicle) {
        activity.atlPerformCreate(icicle);
    }

    private void validateNotAppThread() {
        if (Looper.myLooper() == mApp.main_looper) {
            throw new RuntimeException("This method can not be called from the main application thread");
        }
    }

    private static final class EmptyRunnable implements Runnable {
        public void run() {
        }
    }

    private static final class SyncRunnable implements Runnable {
        private final Runnable mTarget;
        private boolean mComplete;

        public SyncRunnable(Runnable target) {
            mTarget = target;
        }

        public void run() {
            mTarget.run();
            synchronized (this) {
                mComplete = true;
                notifyAll();
            }
        }

        public void waitForComplete() {
            synchronized (this) {
                while (!mComplete) {
                    try {
                        wait();
                    } catch (InterruptedException e) {
                    }
                }
            }
        }
    }

    private static final class Idler implements MessageQueue.IdleHandler {
        private final Runnable mCallback;
        private boolean mIdle;

        public Idler(Runnable callback) {
            mCallback = callback;
        }

        public final boolean queueIdle() {
            if (mCallback != null) {
                mCallback.run();
            }
            synchronized (this) {
                mIdle = true;
                notifyAll();
            }
            return false;
        }

        public void waitForIdle() {
            synchronized (this) {
                while (!mIdle) {
                    try {
                        wait();
                    } catch (InterruptedException e) {
                    }
                }
            }
        }
    }
}
