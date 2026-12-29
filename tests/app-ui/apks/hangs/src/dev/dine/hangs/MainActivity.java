// SPDX-License-Identifier: MIT
package dev.dine.hangs;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import dalvik.system.VMDebug;
import java.util.concurrent.CountDownLatch;

/* An app whose main thread hangs: each button's click handler is one way. "hang" goes on when the bystander APK
 * releases it, "hang a while" by itself after three limits. "hold collection", "hold pause" and "hold long" keep the VM, "hang, hold"
 * later than the hang. "hang, crash" has another thread crash meanwhile. "slow touch" and a key are slow, no hang. */
public class MainActivity extends Activity {
	private static final int VM_HELD_MS = 9000;
	private boolean hangs_in_the_back;

	// set by every start of the suites
	private static int inputLimit() {
		return Integer.parseInt(System.getenv("ATL_WATCH_LIMITS").split(",")[0]);
	}

	// not System.gc, which may leave it for later
	private static void collect() {
		Runtime.getRuntime().gc();
	}

	private static void holdVm(int ms, Runnable stuck) {
		new Thread(() -> ATLTestHooks.holdVm(ms), "hang-holds").start();
		new Thread(() -> {
			SystemClock.sleep(200); // the VM is held by then
			stuck.run();
		}, "hang-waits").start();
	}

	private static void pauseAll() {
		VMDebug.startMethodTracing(System.getProperty("java.io.tmpdir") + "/hang.trace", 1 << 20, 0, false, 0);
		VMDebug.stopMethodTracing();
	}

	private static void deadlock() {
		Object first = new Object(), second = new Object();
		CountDownLatch both = new CountDownLatch(2);
		new Thread(() -> lockBoth(second, first, both), "hang-other").start();
		lockBoth(first, second, both);
	}

	private static void lockBoth(Object first, Object second, CountDownLatch both) {
		synchronized (first) {
			both.countDown();
			try {
				both.await();
			} catch (InterruptedException e) {
				return;
			}
			Hang.log("waits for the other lock");
			synchronized (second) {
				Hang.log("has both locks");
			}
		}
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
		add(list, "hang", () -> Hang.here("a click"));
		add(list, "deadlock", MainActivity::deadlock);
		add(list, "slow", () -> {
			SystemClock.sleep(1500);
			Hang.log("was slow");
		});
		add(list, "hold collection", () -> {
			holdVm(VM_HELD_MS, MainActivity::collect);
			Hang.here("a click");
		});
		add(list, "hold pause", () -> {
			holdVm(VM_HELD_MS, MainActivity::pauseAll);
			Hang.here("a click");
		});
		add(list, "hang, hold", () -> {
			new Thread(() -> {
				SystemClock.sleep(5000);
				holdVm(VM_HELD_MS, MainActivity::collect);
			}).start();
			Hang.here("a click");
		});
		add(list, "hang in the back", () -> {
			hangs_in_the_back = true;
			Hang.log("later");
		});
		add(list, "hang a while", () -> {
			SystemClock.sleep(3 * inputLimit());
			Hang.log("went on");
		});
		add(list, "hold long", () -> {
			holdVm(20000, MainActivity::collect);
			Hang.here("a click");
		});
		add(list, "hang, crash", () -> {
			new Thread(() -> {
				SystemClock.sleep(5000);
				throw new IllegalStateException("crash beside a hang");
			}, "hang-crashes").start();
			Hang.here("a click");
		});
		View slow = new View(this) {
			@Override
			public boolean onTouchEvent(MotionEvent event) {
				SystemClock.sleep(400);
				Hang.log("touch " + event.getActionMasked());
				return true;
			}
		};
		slow.setContentDescription("slow touch");
		list.addView(slow, new LinearLayout.LayoutParams(150, 60));
		setContentView(list);
	}

	@Override
	protected void onStop() {
		super.onStop();
		if (hangs_in_the_back)
			new Handler().post(() -> Hang.here("the back"));
	}

	@Override
	public boolean onKeyDown(int code, KeyEvent event) {
		SystemClock.sleep(400);
		Hang.log("key " + code);
		return true;
	}

	@Override
	protected void onPostResume() {
		super.onPostResume();
		Hang.log("ready");
	}
}
