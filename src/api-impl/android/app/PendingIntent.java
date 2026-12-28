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
 * The API of core/java/android/app/PendingIntent.java at android-17.0.0_r2.
 */

package android.app;

import android.atl.ATLLoadedApp;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.UserHandle;
import android.util.AndroidException;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.WeakHashMap;

/**
 * Holds its operation itself, since there is no activity manager. Equal requests of an app get one
 * object, so FLAG_UPDATE_CURRENT and cancel() reach everyone who holds it.
 */
public final class PendingIntent implements Parcelable {
    public static final int FLAG_ONE_SHOT = 1 << 30;
    public static final int FLAG_NO_CREATE = 1 << 29;
    public static final int FLAG_CANCEL_CURRENT = 1 << 28;
    public static final int FLAG_UPDATE_CURRENT = 1 << 27;
    public static final int FLAG_IMMUTABLE = 1 << 26;
    public static final int FLAG_MUTABLE = 1 << 25;
    public static final int FLAG_ALLOW_UNSAFE_IMPLICIT_INTENT = 1 << 24;

    static final int TYPE_ACTIVITY = 0;
    static final int TYPE_SERVICE = 1;
    static final int TYPE_BROADCAST = 2;

    /** The live ones of each app, by request. Both references are weak: the holders keep them. */
    private static final WeakHashMap<ATLLoadedApp, HashMap<Key, WeakReference<PendingIntent>>>
            sCurrent = new WeakHashMap<>();

    /** The last one of getActivities. */
    Intent intent;
    final int type;

    private final Key mKey;
    private final Context mContext; // null: the sending thread's app
    private final ATLLoadedApp mApp; // that made it, null for none
    private final int mFlags;
    private Intent[] mIntents;
    private boolean mCanceled;
    private final Target mTarget = new Target();

    /** Stands for the PendingIntent in a Parcel. */
    private final class Target extends Binder {
        PendingIntent pendingIntent() {
            return PendingIntent.this;
        }
    }

    public static class CanceledException extends AndroidException {
        public CanceledException() {}

        public CanceledException(String name) {
            super(name);
        }

        public CanceledException(Exception cause) {
            super(cause);
        }
    }

    public interface OnFinished {
        void onSendFinished(PendingIntent pendingIntent, Intent intent, int resultCode,
                String resultData, Bundle resultExtras);
    }

    private static final class Key {
        final int type;
        final boolean foreground;
        final int requestCode;
        final int flags;
        final String packageName;
        final Intent[] intents;

        Key(int type, boolean foreground, int requestCode, int flags, String packageName,
                Intent[] intents) {
            this.type = type;
            this.foreground = foreground;
            this.requestCode = requestCode;
            this.flags = flags & ~(FLAG_NO_CREATE | FLAG_CANCEL_CURRENT | FLAG_UPDATE_CURRENT);
            this.packageName = packageName;
            this.intents = new Intent[intents.length];
            for (int i = 0; i < intents.length; i++) {
                this.intents[i] = filterFields(intents[i]);
            }
        }

        /** Without extras: one that reaches the app would keep its entry in sCurrent. */
        private static Intent filterFields(Intent intent) {
            Intent copy = new Intent(intent).replaceExtras((Bundle) null);
            copy.setClipData(null);
            if (copy.getSelector() != null)
                copy.setSelector(filterFields(copy.getSelector()));
            return copy;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Key)) {
                return false;
            }
            Key other = (Key) o;
            if (type != other.type || foreground != other.foreground
                    || requestCode != other.requestCode || flags != other.flags
                    || !packageName.equals(other.packageName)
                    || intents.length != other.intents.length) {
                return false;
            }
            for (int i = 0; i < intents.length; i++) {
                if (!intents[i].filterEquals(other.intents[i])) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public int hashCode() {
            int hash = 37 * type + requestCode;
            for (Intent intent : intents) {
                hash = 37 * hash + intent.filterHashCode();
            }
            return 37 * hash + packageName.hashCode();
        }
    }

    private PendingIntent(Key key, ATLLoadedApp app, Context context, Intent[] intents, int flags) {
        mKey = key;
        type = key.type;
        mApp = app;
        mContext = context;
        mFlags = flags;
        setIntents(intents);
    }

    private void setIntents(Intent[] intents) {
        mIntents = intents;
        intent = intents[intents.length - 1];
    }

    private static PendingIntent get(Context context, int type, boolean foreground,
            int requestCode, Intent[] intents, int flags) {
        ATLLoadedApp app = context != null
                ? context.atl_process_app() : ATLLoadedApp.ofCurrentThread();
        String packageName = context != null
                ? context.getPackageName() : app != null ? app.pkg.packageName : "";
        Intent[] copies = new Intent[intents.length];
        for (int i = 0; i < intents.length; i++) {
            copies[i] = new Intent(intents[i]);
        }
        Key key = new Key(type, foreground, requestCode, flags, packageName, copies);
        // Not the activity that made the request: the PendingIntent can outlive it.
        Context application = context != null ? context.getApplicationContext() : null;
        Context sender = application != null ? application : context;
        synchronized (sCurrent) {
            HashMap<Key, WeakReference<PendingIntent>> current =
                    sCurrent.computeIfAbsent(app, k -> new HashMap<>());
            current.values().removeIf(reference -> reference.get() == null);
            WeakReference<PendingIntent> reference = current.get(key);
            PendingIntent existing = reference != null ? reference.get() : null;
            if (existing != null) {
                if ((flags & FLAG_CANCEL_CURRENT) == 0) {
                    if ((flags & FLAG_UPDATE_CURRENT) != 0) {
                        existing.setIntents(copies);
                    }
                    return existing;
                }
                existing.mCanceled = true;
                current.remove(key);
            }
            if ((flags & FLAG_NO_CREATE) != 0) {
                return null;
            }
            PendingIntent made = new PendingIntent(key, app, sender, copies, flags);
            current.put(key, new WeakReference<>(made));
            return made;
        }
    }

    public static PendingIntent getActivity(Context context, int requestCode, Intent intent,
            int flags) {
        return getActivity(context, requestCode, intent, flags, null);
    }

    public static PendingIntent getActivity(Context context, int requestCode, Intent intent,
            int flags, Bundle options) {
        return getActivities(context, requestCode, new Intent[] {intent}, flags, options);
    }

    public static PendingIntent getActivities(Context context, int requestCode, Intent[] intents,
            int flags) {
        return getActivities(context, requestCode, intents, flags, null);
    }

    public static PendingIntent getActivities(Context context, int requestCode, Intent[] intents,
            int flags, Bundle options) {
        return get(context, TYPE_ACTIVITY, false, requestCode, intents, flags);
    }

    public static PendingIntent getBroadcast(Context context, int requestCode, Intent intent,
            int flags) {
        return get(context, TYPE_BROADCAST, false, requestCode, new Intent[] {intent}, flags);
    }

    public static PendingIntent getService(Context context, int requestCode, Intent intent,
            int flags) {
        return get(context, TYPE_SERVICE, false, requestCode, new Intent[] {intent}, flags);
    }

    public static PendingIntent getForegroundService(Context context, int requestCode,
            Intent intent, int flags) {
        return get(context, TYPE_SERVICE, true, requestCode, new Intent[] {intent}, flags);
    }

    /** @hide A copy of the last intent, without what a send fills in. */
    public Intent getIntent() {
        synchronized (sCurrent) {
            return new Intent(intent);
        }
    }

    public IntentSender getIntentSender() {
        return new IntentSender(this);
    }

    public void cancel() {
        synchronized (sCurrent) {
            mCanceled = true;
            for (HashMap<Key, WeakReference<PendingIntent>> current : sCurrent.values()) {
                current.values().removeIf(reference -> reference.get() == this);
            }
        }
    }

    public void send() throws CanceledException {
        send(null, 0, null, null, null);
    }

    public void send(int code) throws CanceledException {
        send(null, code, null, null, null);
    }

    public void send(Context context, int code, Intent intent) throws CanceledException {
        send(context, code, intent, null, null);
    }

    public void send(int code, OnFinished onFinished, Handler handler) throws CanceledException {
        send(null, code, null, onFinished, handler);
    }

    public void send(Context context, int code, Intent intent, OnFinished onFinished,
            Handler handler, String requiredPermission) throws CanceledException {
        send(context, code, intent, onFinished, handler);
    }

    public void send(Context context, int code, Intent intent, OnFinished onFinished,
            Handler handler, String requiredPermission, Bundle options) throws CanceledException {
        send(context, code, intent, onFinished, handler);
    }

    public void send(Context context, int code, Intent intent, OnFinished onFinished,
            Handler handler) throws CanceledException {
        Intent[] intents;
        synchronized (sCurrent) {
            if (mCanceled) {
                throw new CanceledException();
            }
            intents = mIntents.clone();
        }
        if ((mFlags & FLAG_ONE_SHOT) != 0) {
            cancel();
        }
        for (int i = 0; i < intents.length; i++) {
            intents[i] = new Intent(intents[i]);
        }
        Intent last = intents[intents.length - 1];
        if (intent != null && (mFlags & FLAG_IMMUTABLE) == 0) {
            fillIn(last, intent);
        }
        Context sender = mContext != null
                ? mContext : ATLLoadedApp.ofCurrentThreadOrThrow().getApplication();
        switch (type) {
            case TYPE_ACTIVITY:
                try {
                    for (Intent activity : intents) {
                        sender.startActivity(activity.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    }
                } catch (ActivityNotFoundException e) {
                    throw new CanceledException(e);
                }
                break;
            case TYPE_SERVICE:
                if (mKey.foreground) {
                    sender.startForegroundService(last);
                } else {
                    sender.startService(last);
                }
                break;
            case TYPE_BROADCAST:
                sender.sendBroadcast(last);
                break;
        }
        if (onFinished != null) {
            Looper looper = handler != null ? handler.getLooper() : sender.getMainLooper();
            new Handler(looper).post(() -> onFinished.onSendFinished(this, last, code, null, null));
        }
    }

    /** Intent.fillIn with no flags: what the stored intent has wins. */
    private static void fillIn(Intent stored, Intent other) {
        if (stored.getAction() == null) {
            stored.setAction(other.getAction());
        }
        if (stored.getData() == null && stored.getType() == null) {
            stored.setDataAndType(other.getData(), other.getType());
        }
        if (other.getExtras() != null) {
            Bundle extras = new Bundle(other.getExtras());
            if (stored.getExtras() != null) {
                extras.putAll(stored.getExtras());
            }
            stored.replaceExtras(extras);
        }
    }

    /** @hide The app that made it, which it keeps in memory; null for none. */
    public ATLLoadedApp atlApp() {
        return mApp;
    }

    public String getCreatorPackage() {
        return mContext != null
                ? mKey.packageName : ATLLoadedApp.ofCurrentThreadOrThrow().pkg.packageName;
    }

    @Deprecated
    public String getTargetPackage() {
        return getCreatorPackage();
    }

    public int getCreatorUid() {
        return (mContext != null ? mContext.atl_process_app()
                : ATLLoadedApp.ofCurrentThreadOrThrow()).pkg.applicationInfo.uid;
    }

    public UserHandle getCreatorUserHandle() {
        return new UserHandle(UserHandle.getUserId(getCreatorUid()));
    }

    public boolean isImmutable() {
        return (mFlags & FLAG_IMMUTABLE) != 0;
    }

    public boolean isActivity() {
        return type == TYPE_ACTIVITY;
    }

    public boolean isForegroundService() {
        return mKey.foreground;
    }

    public boolean isService() {
        return type == TYPE_SERVICE && !mKey.foreground;
    }

    public boolean isBroadcast() {
        return type == TYPE_BROADCAST;
    }

    @Override
    public String toString() {
        return "PendingIntent{" + Integer.toHexString(System.identityHashCode(this)) + ": type="
                + type + " " + intent + "}";
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel out, int flags) {
        out.writeStrongBinder(mTarget);
    }

    public static final Parcelable.Creator<PendingIntent> CREATOR =
            new Parcelable.Creator<PendingIntent>() {
        @Override
        public PendingIntent createFromParcel(Parcel in) {
            return readPendingIntentOrNullFromParcel(in);
        }

        @Override
        public PendingIntent[] newArray(int size) {
            return new PendingIntent[size];
        }
    };

    public static void writePendingIntentOrNullToParcel(PendingIntent sender, Parcel out) {
        out.writeStrongBinder(sender != null ? sender.mTarget : null);
    }

    public static PendingIntent readPendingIntentOrNullFromParcel(Parcel in) {
        IBinder target = in.readStrongBinder();
        return target instanceof Target ? ((Target) target).pendingIntent() : null;
    }
}
