// SPDX-License-Identifier: MIT
package dev.dine.crashesnative;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.content.res.AssetManager;
import android.database.sqlite.SQLiteDatabase;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.net.ConnectivityManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.widget.Button;
import android.widget.LinearLayout;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.function.BooleanSupplier;

/* A button for each way the app ends, or lives on, in the presence of another app. Its threads'
 * names start with "fail-". */
public class EndsActivity extends Activity {
	private interface Case {
		void run() throws Exception;
	}

	private LinearLayout list, row;
	private static volatile boolean full;

	private static void log(String line) {
		MainActivity.log(line);
	}

	private static Thread thread(String name, Case body) {
		Thread thread = new Thread(() -> {
			try {
				body.run();
			} catch (Exception e) {
				throw new IllegalStateException(e.getMessage(), e);
			}
		}, "fail-" + name);
		thread.start();
		return thread;
	}

	private static void loop() {
		thread("loop", () -> {
			for (long i = 0;; i++)
				if (i < 0)
					log("overflow");
		});
	}

	private static void hang() throws InterruptedException {
		while (true)
			Thread.sleep(1000);
	}

	private void add(String label, Case body) {
		if (row == null || row.getChildCount() == 3) {
			row = new LinearLayout(this);
			list.addView(row);
		}
		Button button = new Button(this);
		button.setText(label);
		button.setOnClickListener(v -> {
			try {
				body.run();
			} catch (RuntimeException e) {
				throw e;
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
		});
		row.addView(button, new LinearLayout.LayoutParams(150, 40));
	}

	private static void jniError() {
		try {
			Method open = AssetManager.class.getDeclaredMethod("nativeOpen", long.class, String.class, int.class);
			open.setAccessible(true);
			open.invoke(null, 0L, null, 0);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	private void deviceHung() {
		HandlerThread looper = new HandlerThread("fail-looper");
		looper.start();
		((ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE)).registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback(),
				new Handler(looper.getLooper()));
		thread("holder", () -> {
			synchronized (looper.getLooper().getQueue()) {
				log("holds the queue");
				hang();
			}
		});
	}

	private static HandlerThread looper(String name) {
		HandlerThread looper = new HandlerThread("fail-" + name) {
			@Override
			public void run() {
				super.run();
				log("went on after its loop");
			}
		};
		looper.start();
		return looper;
	}

	/* The app ends while they wait, between two waits, and in a message of shared code. */
	private static void loopers() throws InterruptedException {
		thread("own-looper", () -> {
			Looper.prepare();
			Looper.loop();
			log("went on after its loop");
		});
		looper("idle");
		List<Handler> woken = new ArrayList<>();
		for (int i = 0; i < 8; i++)
			woken.add(new Handler(looper("woken-" + i).getLooper()));
		thread("waker", () -> {
			while (true) {
				for (Handler handler : woken) {
					handler.removeMessages(1);
					handler.sendEmptyMessageDelayed(1, 100000); // a wake and a second wait, without a message
				}
			}
		});
		new Handler(looper("busy").getLooper()).post(ATLTestHooks.busy(500));
		Thread.sleep(200);
		throw new IllegalStateException("beside loopers");
	}

	private static void spin(int ms, BooleanSupplier over) {
		for (long end = System.nanoTime() + ms * 1000000L; !over.getAsBoolean() && System.nanoTime() < end;)
			;
	}

	private static void held() throws InterruptedException {
		SQLiteDatabase base = SQLiteDatabase.create(null);
		base.addCustomFunction("told", 1, args -> log("held call from C"));
		CountDownLatch inside = new CountDownLatch(1);
		thread("crasher", () -> {
			inside.await();
			throw new IllegalStateException("beside a held lock");
		});
		synchronized (Integer.class) {
			inside.countDown();
			spin(30000, () -> ATLTestHooks.appHasEnded());
			spin(1000, () -> false); // the end's stop follows
			base.execSQL("create table t as select told(1)");
			log("held block's end");
		}
		log("held on");
	}

	private static List<byte[]> fill() {
		List<byte[]> blocks = new ArrayList<>(4096);
		for (int size = 1 << 20; size >= 1 << 10;) {
			try {
				blocks.add(new byte[size]);
			} catch (OutOfMemoryError e) {
				size /= 2;
			}
		}
		return blocks;
	}

	private static void fullHeap() {
		AudioTrack track = new AudioTrack(AudioManager.STREAM_MUSIC, 44100, AudioFormat.CHANNEL_OUT_MONO,
				AudioFormat.ENCODING_PCM_16BIT, 8192, AudioTrack.MODE_STREAM);
		track.play();
		thread("holder", () -> {
			List<byte[]> blocks = fill(); // this thread's alone: its end frees them
			full = true;
			hang();
			blocks.clear(); // never: it keeps them reachable
		});
		while (!full)
			;
		byte[] more = new byte[1 << 22];
		log("a heap that wasn't full " + more.length);
	}

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		list = new LinearLayout(this);
		list.setOrientation(LinearLayout.VERTICAL);
		Looper main = Looper.myLooper();
		Runnable thrower = () -> { throw new IllegalStateException("in a delivery"); };
		add("alive", () -> log("alive"));
		add("crash", () -> { throw new IllegalStateException("on main"); });
		add("device", () -> {
			loop();
			ATLTestHooks.deliver(thrower, 1, true);
		});
		add("device handler", () -> {
			Thread.setDefaultUncaughtExceptionHandler((thread, e) -> log("handled on " + thread.getName() + " of the app "
					+ (Looper.getMainLooper() == main) + ": " + e.getMessage()));
			ATLTestHooks.deliver(thrower, 1, true);
		});
		add("device hung", this::deviceHung);
		add("hung handler", () -> {
			Thread.setDefaultUncaughtExceptionHandler((thread, e) -> {
				if (Looper.myLooper() == main)
					return;
				log("handler hangs");
				while (true) {
					try {
						hang();
					} catch (InterruptedException again) {
					}
				}
			});
			ATLTestHooks.deliver(thrower, 1, true);
		});
		add("outside", () -> ATLTestHooks.deliver(thrower, 8, false));
		add("held", EndsActivity::held);
		add("jni error", EndsActivity::jniError);
		add("null name", () -> getAssets().openNonAsset(null));
		add("references", () -> ATLTestHooks.leakGlobals(51201));
		add("error in text", () -> {
			throw new IllegalStateException() {
				@Override
				public String getMessage() {
					jniError();
					return "went on after a JNI error";
				}
			};
		});
		add("full heap", EndsActivity::fullHeap);
		add("loopers", EndsActivity::loopers);
		add("finish thread", () -> {
			loop();
			thread("waiter", () -> {
				synchronized (EndsActivity.class) {
					EndsActivity.class.wait();
				}
			});
			finish();
		});
		setContentView(list);
	}

	@Override
	protected void onResume() {
		super.onResume();
		new Handler().post(() -> log("ready ends"));
	}
}
