// SPDX-License-Identifier: MIT
package dev.dine.bystander;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.text.style.UnderlineSpan;
import android.util.Log;
import android.widget.Button;
import android.widget.LinearLayout;
import java.util.List;
import java.util.TreeSet;

/* The app beside one that ends: "net" changes the test network, whose events it logs, "left" logs which
 * threads of the crashes-native, exits and crashes APKs are still there 5 s on, or "none" once they are gone, "memory"
 * logs that a heap that got full has room again, "shared" asks for a key that an ending app may hold,
 * "turns" takes all turns of ATLTestHooks once they are free; "give" gives the network's back before,
 * "garbage" logs what is left of the apps that ended; "clip" keeps what it reads from the clipboard; "go"
 * lets the crashes APK's BackActivity crash, "release" lets the hangs APK's main thread go on, "hold vm" lets no collection end for a while. */
public class MainActivity extends Activity {
	private static final int VM_HELD_MS = 9000;
	private int changes, events;
	private ClipData clip; // another app's

	private static void log(String line) {
		Log.i("watch", "watch " + line);
	}

	private void change(boolean connected) {
		ATLTestHooks.setNetwork(connected, connected, false, false, 1 << NetworkCapabilities.TRANSPORT_WIFI, "test0", 7);
		ATLTestHooks.networkChanged();
	}

	private static boolean isWatched(String thread) {
		return thread.startsWith("fail-") || thread.startsWith("ends-") || thread.startsWith("crash-");
	}

	private static void logLeft() {
		new Thread(() -> {
			TreeSet<String> left = new TreeSet<>();
			for (int i = 0; i < 50; i++) {
				left.clear();
				for (Thread thread : Thread.getAllStackTraces().keySet())
					if (isWatched(thread.getName()))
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

	private void readClip() {
		clip = ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).getPrimaryClip();
		ClipData.Item item = clip.getItemAt(0);
		Spanned text = (Spanned)item.getText();
		log("clip " + text + " styles " + text.getSpans(0, text.length(), StyleSpan.class).length + " underlines " +
		    text.getSpans(0, text.length(), UnderlineSpan.class).length + " of " +
		    text.getSpans(0, text.length(), Object.class).length);
		String beside;
		try {
			beside = item.getIntent().getStringExtra("beside");
		} catch (RuntimeException e) {
			beside = e.getClass().getSimpleName();
		}
		log("clip beside " + beside);
	}

	private static void askShared() {
		long begin = SystemClock.uptimeMillis();
		new Thread(() -> {
			ATLTestHooks.shared.computeIfAbsent("key", key -> "watch");
			ATLTestHooks.shared.remove("key");
			log("shared answered " + (SystemClock.uptimeMillis() - begin < 3000 ? "at once" : "late"));
		}).start();
	}

	private void add(LinearLayout list, String label, Runnable action) {
		Button button = new Button(this);
		button.setText(label);
		button.setOnClickListener(v -> action.run());
		list.addView(button, new LinearLayout.LayoutParams(150, 36));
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
		add(list, "shared", MainActivity::askShared);
		add(list, "exit", () -> System.exit(4));
		add(list, "unblock", ATLTestHooks::unblock);
		add(list, "garbage", () -> new Thread(() -> {
			try {
				List<String> left = ATLTestHooks.leftOfRuns(15000);
				log("garbage: " + (left == null ? "no app ended" : left.isEmpty() ? "all of it" : "all but " + left));
			} catch (InterruptedException e) {
				log("interrupted");
			}
		}).start());
		add(list, "clip", this::readClip);
		add(list, "go", () -> ATLTestHooks.shared.put("crash", "go"));
		add(list, "release", () -> ATLTestHooks.shared.put("hang", "release"));
		add(list, "give", ATLTestHooks::releaseNetwork);
		add(list, "hold vm", () -> new Thread(() -> {
			log("holds the vm");
			ATLTestHooks.holdVm(VM_HELD_MS);
		}).start());
		add(list, "turns", () -> new Thread(() -> {
			try {
				ATLTestHooks.takeAll();
				log("has all turns");
			} catch (InterruptedException e) {
				log("interrupted");
			}
		}).start());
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
