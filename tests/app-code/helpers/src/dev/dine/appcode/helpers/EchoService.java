// SPDX-License-Identifier: MIT
package dev.dine.appcode.helpers;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

// logs its calls
public class EchoService extends Service {
	public static final BlockingQueue<String> calls = new LinkedBlockingQueue<>();

	public static String next() throws InterruptedException {
		return calls.poll(5, TimeUnit.SECONDS);
	}

	@Override
	public void onCreate() {
		calls.add("create");
	}

	@Override
	public int onStartCommand(Intent intent, int flags, int startId) {
		calls.add("start " + startId);
		return super.onStartCommand(intent, flags, startId);
	}

	@Override
	public IBinder onBind(Intent intent) {
		calls.add("bind");
		return new Binder();
	}

	@Override
	public boolean onUnbind(Intent intent) {
		calls.add("unbind");
		return super.onUnbind(intent);
	}

	@Override
	public void onDestroy() {
		calls.add("destroy");
	}
}
