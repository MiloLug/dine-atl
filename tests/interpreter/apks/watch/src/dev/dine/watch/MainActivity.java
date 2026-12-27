// SPDX-License-Identifier: MIT
package dev.dine.watch;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import android.widget.Button;
import android.widget.LinearLayout;
import java.util.TreeSet;

/* The app beside one that ends: "net" changes the test network, whose events it logs, "left" logs which
 * threads of the fail APK are still there 5 s on, or "none" once they are gone, "memory" logs that
 * a heap that got full has room again. */
public class MainActivity extends Activity {
	private int changes, events;

	private static void log(String line) {
		Log.i("watch", "watch " + line);
	}

	private void change(boolean connected) {
		ATLTestHooks.setNetwork(connected, connected, false, false, 1 << NetworkCapabilities.TRANSPORT_WIFI, "test0", 7);
		ATLTestHooks.networkChanged();
	}

	private static void logLeft() {
		new Thread(() -> {
			TreeSet<String> left = new TreeSet<>();
			for (int i = 0; i < 50; i++) {
				left.clear();
				for (Thread thread : Thread.getAllStackTraces().keySet())
					if (thread.getName().startsWith("fail-"))
						left.add(thread.getName());
				if (left.isEmpty())
					break;
				try {
					Thread.sleep(100);
				} catch (InterruptedException e) {
					return;
				}
			}
			log("left " + (left.isEmpty() ? "none" : left));
		}).start();
	}

	// allocates nothing while the heap is full: an OutOfMemoryError would end this app
	private static void waitForMemory() {
		Runtime vm = Runtime.getRuntime();
		long most = vm.maxMemory();
		while (vm.totalMemory() - vm.freeMemory() < most * 9 / 10)
			SystemClock.sleep(20);
		while (vm.totalMemory() - vm.freeMemory() > most / 2) {
			vm.gc();
			SystemClock.sleep(50);
		}
		log("memory again");
	}

	private void add(LinearLayout list, String label, Runnable action) {
		Button button = new Button(this);
		button.setText(label);
		button.setOnClickListener(v -> action.run());
		list.addView(button, new LinearLayout.LayoutParams(150, 40));
	}

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		LinearLayout list = new LinearLayout(this);
		list.setOrientation(LinearLayout.VERTICAL);
		add(list, "net", () -> change(++changes % 2 == 1));
		add(list, "left", MainActivity::logLeft);
		add(list, "finish", this::finish);
		add(list, "memory", () -> new Thread(MainActivity::waitForMemory).start());
		setContentView(list);
		try {
			ATLTestHooks.takeNetwork();
		} catch (InterruptedException e) {
			throw new IllegalStateException(e);
		}
		change(false);
		((ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE)).registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
			@Override
			public void onAvailable(Network network) {
				log("event " + ++events + " available");
			}

			@Override
			public void onLost(Network network) {
				log("event " + ++events + " lost");
			}
		}, new Handler());
		new Handler().post(() -> log("ready"));
	}

	@Override
	protected void onDestroy() {
		ATLTestHooks.releaseNetwork();
		super.onDestroy();
	}
}
