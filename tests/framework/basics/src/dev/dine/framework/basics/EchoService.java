// SPDX-License-Identifier: MIT
package dev.dine.framework.basics;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

// ContextTest's service, found by action: logs its calls
public class EchoService extends Service {
	static final BlockingQueue<String> calls = new LinkedBlockingQueue<>();

	static String next() throws InterruptedException {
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
	public void onDestroy() {
		calls.add("destroy");
	}
}
