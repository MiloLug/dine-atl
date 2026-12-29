// SPDX-License-Identifier: MIT
package dev.dine.exits;

import android.app.Activity;
import android.app.AlertDialog;
import android.atl.ATLTestHooks;
import android.os.Bundle;
import android.os.Handler;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ForkJoinPool;

/* A button for each way the app exits. Its threads' names start with "ends-". */
public class MainActivity extends Activity {
	private final Map<String, Runnable> buttons = new HashMap<>();
	private LinearLayout list, row;

	public MainActivity() {
		Step.at("constructor");
	}

	static void log(String line) {
		Log.i("ends", "ends " + line);
	}

	private static void hang() {
		while (true)
			SystemClock.sleep(1000);
	}

	private static Thread thread(String name, Runnable body) {
		return new Thread(body, "ends-" + name);
	}

	static void hook(String name, Runnable body) {
		Runtime.getRuntime().addShutdownHook(thread(name, () -> {
			log(name + " runs");
			body.run();
			log(name + " done");
		}));
	}

	void add(String label, Runnable body) {
		if (row == null || row.getChildCount() == 3) {
			row = new LinearLayout(this);
			list.addView(row);
		}
		Button button = new Button(this);
		button.setText(label);
		button.setOnClickListener(v -> body.run());
		buttons.put(label, body);
		row.addView(button, new LinearLayout.LayoutParams(150, 40));
	}

	void does(String label) {
		buttons.get(label).run();
	}

	static void exit(int status) {
		try {
			System.exit(status);
		} finally {
			log("went on after its exit");
		}
	}

	// another app asks for the same key meanwhile
	private static void exitUnderSharedLock(int status) {
		ATLTestHooks.shared.computeIfAbsent("key", key -> {
			log("holds the key");
			exit(status);
			return "ends";
		});
	}

	private static class HangingText extends RuntimeException {
		@Override
		public String getMessage() {
			log("text hangs");
			hang();
			return null;
		}
	}

	private static void ownHandler(int status) {
		Thread.setDefaultUncaughtExceptionHandler((thread, e) -> {
			log("handles " + e.getClass().getSimpleName());
			exit(status);
		});
	}

	private static void crashSoon() {
		new Handler().postDelayed(() -> {
			throw new IllegalStateException("later");
		}, 1500);
	}

	@Override
	protected void onResume() {
		super.onResume();
		Step.at("resume");
	}

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		Step.at("create");
		list = new LinearLayout(this);
		list.setOrientation(LinearLayout.VERTICAL);
		add("exit", () -> exit(3));
		add("hooks", () -> {
			hook("hook one", () -> SystemClock.sleep(200));
			hook("hook two", () -> {});
			exit(3);
		});
		add("hook exits", () -> {
			hook("hook", () -> exit(4));
			exit(3);
		});
		add("hook crash", () -> {
			hook("hook", () -> {
				Thread crash = thread("crash", () -> {
					throw new IllegalStateException("beside a hook");
				});
				crash.start();
				try {
					crash.join();
				} catch (InterruptedException e) {
					log("hook interrupted");
				}
			});
			exit(3);
		});
		add("hook start", () -> {
			Runtime.getRuntime().addShutdownHook(new Thread("ends-start") {
				@Override
				public synchronized void start() {
					log("hook start hangs");
					hang();
				}
			});
			exit(3);
		});
		add("hook hangs", () -> {
			hook("hook", MainActivity::hang);
			exit(3);
		});
		add("exit shared", () -> {
			hook("hook", () -> SystemClock.sleep(4000));
			exitUnderSharedLock(3);
		});
		add("handler", () -> {
			hook("hook", () -> {});
			ownHandler(7);
			throw new IllegalStateException("for the own handler");
		});
		add("handler shared", () -> {
			Thread.setDefaultUncaughtExceptionHandler((thread, e) -> exitUnderSharedLock(7));
			throw new HangingText();
		});
		add("kill", () -> {
			hook("hook", () -> {});
			Process.killProcess(Process.myPid());
			log("went on after its kill");
		});
		add("halt", () -> {
			hook("hook", () -> {});
			Runtime.getRuntime().halt(5);
			log("went on after its halt");
		});
		add("exit pool", () -> ForkJoinPool.commonPool().execute(() -> {
			log("exits on " + Thread.currentThread().getName());
			exit(3);
		}));
		add("exit thread", () -> thread("exit", () -> exit(3)).start());
		add("interrupts", () -> {
			for (int i = 0; i < 4; i++) {
				new Thread("ends-interrupt-" + i) {
					@Override
					public void interrupt() {
						hang();
					}

					@Override
					public void run() {
						hang();
					}
				}.start();
			}
			exit(3);
		});
		add("native read", () -> thread("native", ATLTestHooks::block).start());
		add("main stuck", () -> {
			ATLTestHooks.block();
			log("went on after its end");
		});
		add("turns", () -> {
			try {
				ATLTestHooks.takeAll();
				log("has all turns");
			} catch (InterruptedException e) {
				log("interrupted");
			}
		});
		add("hold", () -> {
			Holder.hold(this, list);
			log("holds much");
		});
		add("finish", this::finish);
		add("alert crash", () -> {
			new AlertDialog.Builder(this).setTitle("Ends test").setPositiveButton("OK", null).show();
			crashSoon();
		});
		add("toast crash", () -> {
			Toast.makeText(this, "ends toast", Toast.LENGTH_LONG).show();
			crashSoon();
		});
		add("crash", () -> {
			throw new IllegalStateException("with much held");
		});
		add("clean-up hangs", () -> {
			ATLTestHooks.hangCleanUp();
			exit(3);
		});
		setContentView(list);
		new Handler().post(() -> log("ready"));
	}
}
