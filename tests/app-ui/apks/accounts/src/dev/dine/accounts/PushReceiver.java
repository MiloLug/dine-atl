// SPDX-License-Identifier: MIT
package dev.dine.accounts;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import java.util.HashMap;
import java.util.Map;

/* A UnifiedPush connector's receiver: what the distributor sends, logged with the thread it came on. */
public class PushReceiver extends BroadcastReceiver {
	private static final Map<String, Integer> answers = new HashMap<>();

	static synchronized int answers(String token) {
		return answers.getOrDefault(token, 0);
	}

	private static synchronized void count(String token) {
		answers.put(token, answers(token) + 1);
	}

	@Override
	public void onReceive(Context context, Intent intent) {
		String token = intent.getStringExtra("token");
		boolean main = Looper.myLooper() == Looper.getMainLooper();
		if ("org.unifiedpush.android.connector.NEW_ENDPOINT".equals(intent.getAction())) {
			MainActivity.log("push endpoint " + token + " " + intent.getStringExtra("endpoint") + " main " + main);
		} else {
			StringBuilder hex = new StringBuilder();
			for (byte b : intent.getByteArrayExtra("bytesMessage"))
				hex.append(String.format("%02x", b));
			MainActivity.log("push message " + token + " " + hex + " main " + main);
		}
		count(token);
	}
}
