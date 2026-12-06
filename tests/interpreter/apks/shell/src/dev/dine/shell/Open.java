package dev.dine.shell;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayDeque;

/* The open section: links and files through resolution, on the machine's shell, then on a test
 * shell that opens https, mailto and files, so no row opens a real browser, portal or sheet. Own
 * activities start; the host's entries log their call; the rest throw ActivityNotFoundException. */
class Open {
	private static final int WAIT_MS = 5000;
	private static Open running; // the section an own activity's start reports to

	private final Activity activity;
	private final Handler handler;
	private final Runnable next;
	private final ArrayDeque<Runnable> steps = new ArrayDeque<>();
	private boolean took;

	Open(Activity activity, Handler handler, Runnable next) {
		this.activity = activity;
		this.handler = handler;
		this.next = next;
	}

	private static void log(String line) {
		MainActivity.log("open " + line);
	}

	private static Intent view(String uri) {
		return new Intent(Intent.ACTION_VIEW, Uri.parse(uri));
	}

	// what apps check before a start; each step's start shows it agrees
	private String resolved(Intent intent) {
		ComponentName name = intent.resolveActivity(activity.getPackageManager());
		return name != null ? name.flattenToString() : "null";
	}

	// the host's calls with the app's dirs as <files> and <cache>
	private String hostCalls() throws IOException {
		String calls = ATLTestHooks.shellLog().trim();
		for (File dir : new File[] {activity.getFilesDir(), activity.getCacheDir()}) {
			String tag = dir.equals(activity.getFilesDir()) ? "<files>" : "<cache>";
			calls = calls.replace(dir.getCanonicalPath(), tag).replace(dir.getPath(), tag);
		}
		return calls.replace('\n', '|');
	}

	private void start(String step, Intent intent, boolean waits) {
		log(step + " " + resolved(intent));
		try {
			activity.startActivity(intent);
		} catch (ActivityNotFoundException e) {
			log(step + "-start " + e.getClass().getSimpleName() + " " + e.getMessage());
			advance();
			return;
		}
		if (!waits)
			awaitHost(step, System.currentTimeMillis() + WAIT_MS);
	}

	// the host's call comes in the start's call, or posted after a copy
	private void awaitHost(String step, long end) {
		try {
			String calls = hostCalls();
			if (calls.isEmpty() && System.currentTimeMillis() < end) {
				handler.postDelayed(() -> awaitHost(step, end), 20);
				return;
			}
			log(step + "-host " + calls);
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
		advance();
	}

	static void started(Intent intent) {
		log("started " + intent.getData() + " " + intent.getComponent().getClassName());
		running.advance();
	}

	void result(int requestCode, int resultCode, Intent data) {
		try {
			log("result " + requestCode + " " + resultCode + " " + data + " " + hostCalls());
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
		advance();
	}

	private void advance() {
		Runnable step = steps.poll();
		handler.post(step != null ? step : this::end);
	}

	private void end() {
		running = null;
		if (took)
			ATLTestHooks.releaseShell();
		next.run();
	}

	void run() {
		running = this;
		try (OutputStream out = new FileOutputStream(new File(activity.getFilesDir(), "note.txt"))) {
			out.write("note".getBytes());
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
		// the machine's: headless opens nothing; elsewhere nothing starts, the answer only shows
		steps.add(() -> {
			Intent https = view("https://example.com/a");
			if (resolved(https).equals("null"))
				start("machine-https", https, false);
			else {
				log("machine-https " + resolved(https));
				advance();
			}
		});
		steps.add(() -> {
			try {
				ATLTestHooks.takeShell();
			} catch (InterruptedException e) {
				throw new RuntimeException(e);
			}
			took = true;
			ATLTestHooks.shellOpens(new String[] {"https", "mailto"}, true);
			advance();
		});
		steps.add(() -> start("own-scheme", view("dineshell:one"), true));
		steps.add(() -> start("own-link", view("https://shell.dine.example/a").addCategory(Intent.CATEGORY_BROWSABLE), true));
		steps.add(() -> start("other-link", view("https://example.com/b"), false));
		steps.add(() -> start("mailto", new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:dine@example.com")), false));
		steps.add(() -> start("market", view("market://details?id=dev.dine.shell"), false));
		steps.add(() -> start("own-file", view(Files.uri("note.txt").toString()), false));
		steps.add(() -> start("pipe-file", view(Files.uri("pipe.txt").toString()), false));
		steps.add(() -> {
			try (InputStream in = new FileInputStream(new File(activity.getCacheDir(), "atl-shell/pipe.txt"))) {
				byte[] bytes = new byte[64];
				int n = in.read(bytes);
				log("pipe-copy " + new String(bytes, 0, Math.max(n, 0)));
			} catch (IOException e) {
				log("pipe-copy " + e);
			}
			advance();
		});
		steps.add(() -> start("explicit", new Intent().setComponent(new ComponentName("dev.dine.shell", "dev.dine.shell.Nope")), false));
		steps.add(() -> {
			Intent link = view("https://example.com/c");
			log("for-result " + resolved(link));
			activity.startActivityForResult(link, 7);
		});
		advance();
	}
}
