/*
 * Portions Copyright (C) 2009 The Android Open Source Project, from
 * core/java/android/content/IntentSender.java at android-security-10.0.0_r75,
 * Apache License 2.0; see licensing/AOSP.md.
 */
package android.content;

import android.app.PendingIntent;
import android.atl.ATLLoadedApp;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.UserHandle;
import android.util.AndroidException;

/** Stands for one {@link PendingIntent}: there is no activity manager process to hold a sender. */
public class IntentSender implements Parcelable {
    private final PendingIntent mTarget;

    /* Copyright (C) 2009 The Android Open Source Project */
    /**
     * Exception thrown when trying to send through a PendingIntent that
     * has been canceled or is otherwise no longer able to execute the request.
     */
    public static class SendIntentException extends AndroidException {
        public SendIntentException() {
        }

        public SendIntentException(String name) {
            super(name);
        }

        public SendIntentException(Exception cause) {
            super(cause);
        }
    }

    /**
     * Callback interface for discovering when a send operation has
     * completed.  Primarily for use with a IntentSender that is
     * performing a broadcast, this provides the same information as
     * calling {@link Context#sendOrderedBroadcast(Intent, String,
     * android.content.BroadcastReceiver, Handler, int, String, Bundle)
     * Context.sendBroadcast()} with a final BroadcastReceiver.
     */
    public interface OnFinished {
        /**
         * Called when a send operation as completed.
         *
         * @param IntentSender The IntentSender this operation was sent through.
         * @param intent The original Intent that was sent.
         * @param resultCode The final result code determined by the send.
         * @param resultData The final data collected by a broadcast.
         * @param resultExtras The final extras collected by a broadcast.
         */
        void onSendFinished(IntentSender IntentSender, Intent intent,
                int resultCode, String resultData, Bundle resultExtras);
    }

    /** @hide */
    public IntentSender(PendingIntent target) {
        mTarget = target;
    }

    /** @hide PendingIntent's. */
    public ATLLoadedApp atlApp() {
        return mTarget.atlApp();
    }

    /**
     * Perform the operation associated with this IntentSender, allowing the
     * caller to specify information about the Intent to use and be notified
     * when the send has completed.
     *
     * @param context The Context of the caller.  This may be null if
     * <var>intent</var> is also null.
     * @param code Result code to supply back to the IntentSender's target.
     * @param intent Additional Intent data.  See {@link Intent#fillIn
     * Intent.fillIn()} for information on how this is applied to the
     * original Intent.  Use null to not modify the original Intent.
     * @param onFinished The object to call back on when the send has
     * completed, or null for no callback.
     * @param handler Handler identifying the thread on which the callback
     * should happen.  If null, the callback will happen on the sender's thread.
     *
     * @throws SendIntentException Throws CanceledIntentException if the IntentSender
     * is no longer allowing more intents to be sent through it.
     */
    public void sendIntent(Context context, int code, Intent intent,
            OnFinished onFinished, Handler handler) throws SendIntentException {
        sendIntent(context, code, intent, onFinished, handler, null);
    }

    /**
     * As {@link #sendIntent(Context, int, Intent, OnFinished, Handler)}.
     *
     * @param requiredPermission Name of permission that a recipient of the PendingIntent
     * is required to hold.  Ignored, as {@link Context#sendBroadcast(Intent, String)} does
     * (:=general-todo::ATL-278=:).
     */
    public void sendIntent(Context context, int code, Intent intent,
            OnFinished onFinished, Handler handler, String requiredPermission)
            throws SendIntentException {
        final Intent sent = mTarget.getIntent();
        if (intent != null) {
            sent.putExtras(intent);
        }
        try {
            mTarget.send(context, code, intent);
        } catch (PendingIntent.CanceledException e) {
            throw new SendIntentException(e);
        }
        if (onFinished == null) {
            return;
        }
        final Runnable finished = () -> onFinished.onSendFinished(this, sent, code, null, null);
        if (handler != null) {
            handler.post(finished);
        } else {
            finished.run();
        }
    }

    /**
     * Return the package name of the application that created this
     * IntentSender, that is the identity under which you will actually be
     * sending the Intent.
     *
     * @return The package name of the PendingIntent, or null if there is
     * none associated with it.
     */
    public String getCreatorPackage() {
        return mTarget.getCreatorPackage();
    }

    /**
     * Return the uid of the application that created this
     * PendingIntent, that is the identity under which you will actually be
     * sending the Intent.
     */
    public int getCreatorUid() {
        return mTarget.getCreatorUid();
    }

    /** Return the user handle of the application that created this PendingIntent. */
    public UserHandle getCreatorUserHandle() {
        return new UserHandle(UserHandle.getUserId(getCreatorUid()));
    }

    /**
     * Comparison operator on two IntentSender objects, such that true
     * is returned then they both represent the same operation from the
     * same package.
     */
    @Override
    public boolean equals(Object otherObj) {
        return otherObj instanceof IntentSender
                && mTarget.equals(((IntentSender) otherObj).mTarget);
    }

    @Override
    public int hashCode() {
        return mTarget.hashCode();
    }

    @Override
    public String toString() {
        return "IntentSender{" + Integer.toHexString(System.identityHashCode(this)) + ": "
                + mTarget + '}';
    }

    /** Carries the target through a parcel, which can only pass a binder by reference. */
    private static final class Target extends Binder {
        final PendingIntent mIntent;

        Target(PendingIntent intent) {
            mIntent = intent;
        }
    }

    public int describeContents() {
        return 0;
    }

    public void writeToParcel(Parcel out, int flags) {
        out.writeStrongBinder(new Target(mTarget));
    }

    public static final Parcelable.Creator<IntentSender> CREATOR =
            new Parcelable.Creator<IntentSender>() {
        public IntentSender createFromParcel(Parcel in) {
            final IBinder target = in.readStrongBinder();
            return target instanceof Target ? new IntentSender(((Target) target).mIntent) : null;
        }

        public IntentSender[] newArray(int size) {
            return new IntentSender[size];
        }
    };

    /**
     * Convenience function for writing either a IntentSender or null pointer to
     * a Parcel.  You must use this with {@link #readIntentSenderOrNullFromParcel}
     * for later reading it.
     *
     * @param sender The IntentSender to write, or null.
     * @param out Where to write the IntentSender.
     */
    public static void writeIntentSenderOrNullToParcel(IntentSender sender, Parcel out) {
        out.writeStrongBinder(sender != null ? new Target(sender.mTarget) : null);
    }

    /**
     * Convenience function for reading either a Messenger or null pointer from
     * a Parcel.  You must have previously written the Messenger with
     * {@link #writeIntentSenderOrNullToParcel}.
     *
     * @param in The Parcel containing the written Messenger.
     *
     * @return Returns the Messenger read from the Parcel, or null if null had
     * been written.
     */
    public static IntentSender readIntentSenderOrNullFromParcel(Parcel in) {
        return CREATOR.createFromParcel(in);
    }
}
