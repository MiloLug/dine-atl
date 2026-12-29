// SPDX-License-Identifier: MIT
package dev.dine.appcode.helpers;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;

import java.util.Arrays;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

// a UnifiedPush connector's receiver
public class PushReceiver extends BroadcastReceiver {
	public static final BlockingQueue<String> heard = new LinkedBlockingQueue<>();

	@Override
	public void onReceive(Context context, Intent intent) {
		String what = "org.unifiedpush.android.connector.NEW_ENDPOINT".equals(intent.getAction())
		                  ? "endpoint " + intent.getStringExtra("endpoint")
		                  : "message " + Arrays.toString(intent.getByteArrayExtra("bytesMessage"));
		heard.add(intent.getStringExtra("token") + " " + what + (Looper.myLooper() == Looper.getMainLooper() ? "" : " off main"));
	}
}
