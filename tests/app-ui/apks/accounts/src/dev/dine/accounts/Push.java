// SPDX-License-Identifier: MIT
package dev.dine.accounts;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.content.Intent;
import android.os.Handler;

/* The push section: the distributors the system lists for a UnifiedPush REGISTER; with none, a
 * registration sent anyway gets no answer. A distributor's endpoint and message, sent through the
 * hooks, reach PushReceiver. The app was exported at its start (its MESSAGE receiver). */
class Push {
	// longer than a delivery through the main loop takes
	private static final int WAIT_MS = 300;
	private static final int ANSWER_MS = 5000;
	static final String REGISTER = "org.unifiedpush.android.distributor.REGISTER";

	private final Activity activity;
	private final Handler handler;
	private final Runnable next;

	Push(Activity activity, Handler handler, Runnable next) {
		this.activity = activity;
		this.handler = handler;
		this.next = next;
	}

	private static void log(String line) {
		MainActivity.log("push " + line);
	}

	private void awaitHookAnswers(long deadline) {
		if (PushReceiver.answers("dine-hook") < 2 && System.currentTimeMillis() < deadline) {
			handler.postDelayed(() -> awaitHookAnswers(deadline), 20);
			return;
		}
		log("hook answers " + PushReceiver.answers("dine-hook"));
		next.run();
	}

	void run() {
		int distributors = activity.getPackageManager().queryBroadcastReceivers(new Intent(REGISTER), 0).size();
		log("distributors " + distributors);
		// a real distributor (the Linux desktop's) would keep the registration
		if (distributors == 0) {
			Intent register = new Intent(REGISTER);
			register.putExtra("token", "dine-register");
			register.putExtra("application", activity.getPackageName());
			activity.sendBroadcast(register);
		}
		handler.postDelayed(() -> {
			log("register answers " + PushReceiver.answers("dine-register"));
			String pkg = activity.getPackageName();
			// off the main thread, as a distributor's calls come
			new Thread(() -> {
				ATLTestHooks.pushEndpoint(pkg, "dine-hook", "https://push.example/dine");
				ATLTestHooks.pushMessage(pkg, "dine-hook", new byte[] {0, 1, (byte)0xff});
			}).start();
			awaitHookAnswers(System.currentTimeMillis() + ANSWER_MS);
		}, WAIT_MS);
	}
}
