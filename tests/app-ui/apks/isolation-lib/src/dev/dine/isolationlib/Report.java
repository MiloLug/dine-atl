// SPDX-License-Identifier: MIT
package dev.dine.isolationlib;

import android.content.AsyncQueryHandler;
import android.content.Context;
import android.content.res.Configuration;
import android.database.Cursor;
import android.net.Uri;
import android.os.Looper;
import android.os.Message;
import android.transition.TransitionInflater;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;

/** What the app that calls it gets through a context of this package: classes of this class's loader, or another's. */
public class Report {
	public static void log(Context context, String who) throws Exception {
		int badge = context.getResources().getIdentifier("badge", "layout", "dev.dine.isolationlib");
		int swap = context.getResources().getIdentifier("swap", "transition", "dev.dine.isolationlib");
		View view = LayoutInflater.from(context).inflate(badge, null);
		Object transition = TransitionInflater.from(context).inflateTransition(swap);
		Log.i("code", who + ": view " + own(view) + ", transition " + own(transition) + ", application "
		                  + (context.getApplicationContext() != null ? "made" : "none"));
		Context gms = context.createPackageContext("com.google.android.gms", Context.CONTEXT_INCLUDE_CODE);
		Class<?> stub = gms.getClassLoader().loadClass("com.google.android.gms.maps.internal.CreatorImpl");
		Log.i("code", who + ": stub class " + System.identityHashCode(stub));
	}

	private static String own(Object object) {
		return object instanceof Badge || object instanceof Swap ? "own" : "ANOTHER'S";
	}

	/** Of context's resources and of those a new context of the package gets. */
	public static void night(Context context, String who) throws Exception {
		Context other = context.createPackageContext("com.google.android.gms", 0).createPackageContext("dev.dine.isolationlib", 0);
		Log.i("code", who + ": night " + night(context) + ", for a new context " + night(other));
	}

	private static boolean night(Context context) {
		int mode = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
		return mode == Configuration.UI_MODE_NIGHT_YES;
	}

	/** Logs whether the query runs on a thread of the app that asks. */
	public static void query(Context context, String who) {
		ThreadGroup group = Thread.currentThread().getThreadGroup();
		new AsyncQueryHandler(context.getContentResolver()) {
			@Override
			protected android.os.Handler createHandler(Looper looper) {
				return new WorkerHandler(looper) {
					@Override
					public void handleMessage(Message msg) {
						Log.i("code", who + ": query on " + (Thread.currentThread().getThreadGroup() == group ? "its" : "ANOTHER'S") + " thread");
						super.handleMessage(msg);
					}
				};
			}

			@Override
			protected void onQueryComplete(int token, Object cookie, Cursor cursor) {
				Log.i("code", who + ": query done");
			}
		}.startQuery(0, null, Uri.parse("content://dev.dine.isolationlib.none/"), null, null, null, null);
	}
}
