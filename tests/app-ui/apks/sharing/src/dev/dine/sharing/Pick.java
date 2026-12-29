// SPDX-License-Identifier: MIT
package dev.dine.sharing;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/* The pick section: picks on the none shell, then on the test shell, which answers them with the
 * app's own files. A result logs whether the start returned first, its code, data, flags and clip. */
class Pick extends Section {
	static final int CODE = 20;
	private static final Uri MEDIA = Uri.parse("content://media/external/images/media");
	private static Pick running; // the section RecreateActivity reports to

	private String step; // whose result comes next
	private boolean returned;

	Pick(Activity activity, Handler handler, Runnable next) {
		super("pick", activity, handler, next);
	}

	private String write(String name, String text) {
		File file = new File(activity.getFilesDir(), name);
		try (OutputStream out = new FileOutputStream(file)) {
			out.write(text.getBytes());
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
		return file.getPath();
	}

	private static Intent open(String type) {
		return new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type);
	}

	private String read(Uri uri) {
		try (InputStream in = activity.getContentResolver().openInputStream(uri)) {
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			byte[] buffer = new byte[256];
			for (int n; (n = in.read(buffer)) > 0;)
				bytes.write(buffer, 0, n);
			return bytes.toString();
		} catch (IOException | RuntimeException e) {
			return e.getClass().getSimpleName();
		}
	}

	private String uri(Uri uri) {
		return uri == null ? "null" : uri.getAuthority() + "/" + uri.getLastPathSegment() + " read " + read(uri);
	}

	String describe(Intent data) {
		if (data == null)
			return "null";
		StringBuilder line = new StringBuilder(uri(data.getData()));
		line.append(" flags ").append(Integer.toHexString(data.getFlags())).append(" clip");
		ClipData clip = data.getClipData();
		if (clip == null)
			line.append(" null");
		for (int i = 0; clip != null && i < clip.getDescription().getMimeTypeCount(); i++)
			line.append(i == 0 ? " " : ",").append(clip.getDescription().getMimeType(i));
		for (int i = 0; clip != null && i < clip.getItemCount(); i++)
			line.append(" | ").append(uri(clip.getItemAt(i).getUri()));
		return line.toString();
	}

	// the host's calls so far, then answer (null: none) once the pick is logged
	private void answer(String step, String[] answer) {
		try {
			log(step + "-host " + hostCalls());
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
		if (answer != null && !ATLTestHooks.shellAnswerPick(answer))
			log(step + " no pick to answer");
	}

	private void pick(String step, Intent intent, String[] answer) {
		log(step + " " + resolved(intent));
		this.step = step;
		returned = false;
		try {
			activity.startActivityForResult(intent, CODE);
		} catch (ActivityNotFoundException e) {
			log(step + "-start " + e.getClass().getSimpleName());
			advance();
			return;
		}
		returned = true;
		if (answer != null)
			handler.post(() -> answer(step, answer));
	}

	void result(int resultCode, Intent data) {
		if (step.equals("create") && data != null) {
			try (OutputStream out = activity.getContentResolver().openOutputStream(data.getData())) {
				out.write("dine".getBytes());
			} catch (IOException e) {
				throw new RuntimeException(e);
			}
		}
		String line = step + "-result " + returned + " " + resultCode + " " + describe(data);
		if (step.equals("get-content") && data != null) {
			try (OutputStream out = activity.getContentResolver().openOutputStream(data.getData())) {
				line += " write ok";
			} catch (IOException | RuntimeException e) {
				line += " write " + e.getClass().getSimpleName();
			}
		}
		log(line);
		advance();
	}

	static void recreated(Activity instance, int count, int requestCode, int resultCode, Intent data) {
		try {
			running.log("recreated-host " + running.hostCalls());
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
		running.log("recreated-result " + count + " " + requestCode + " " + resultCode + " " + running.describe(data));
		instance.finish();
		running.advance();
	}

	// the shell's calls once one comes, then answer; a provider's query waits on another thread meanwhile
	private void awaitPick(String step, String[] answer, long end) {
		try {
			String calls = hostCalls();
			if (calls.isEmpty() && System.currentTimeMillis() < end) {
				handler.postDelayed(() -> awaitPick(step, answer, end), 20);
				return;
			}
			log(step + "-host " + calls);
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
		if (!ATLTestHooks.shellAnswerPick(answer))
			log(step + " no pick to answer");
	}

	private void media(String step, long delayMs, String[] answer) {
		new Thread(() -> {
			try {
				Thread.sleep(delayMs); // the provider reuses a file picked in the last second
			} catch (InterruptedException e) {
				throw new RuntimeException(e);
			}
			String line;
			try (Cursor cursor = activity.getContentResolver().query(MEDIA, new String[] {"_id", "title", "_size"}, null, null, null)) {
				line = cursor == null ? "null" : cursor.moveToFirst() ? cursor.getString(1) + " " + cursor.getLong(2) : "empty";
			}
			handler.post(() -> {
				log(step + "-result " + line);
				advance();
			});
		}, "pick media").start();
		awaitPick(step, answer, System.currentTimeMillis() + delayMs + 5000);
	}

	@Override
	void end() {
		running = null;
		super.end();
	}

	@Override
	void run() {
		running = this;
		String a = write("pick-a.txt", "picked a"), b = write("pick-b.txt", "picked b"), media = write("media.png", "media");
		String made = new File(activity.getFilesDir(), "made.txt").getPath();
		// only the none shell shares nothing: there its pick is cancelled at once, elsewhere a person picks
		steps.add(() -> {
			if (resolved(new Intent(Intent.ACTION_SEND).setType("text/plain")).equals("null"))
				pick("machine", open("*/*"), null);
			else {
				log("machine " + resolved(open("*/*")));
				advance();
			}
		});
		steps.add(() -> {
			takeShell();
			advance();
		});
		steps.add(() -> pick("untyped", new Intent(Intent.ACTION_OPEN_DOCUMENT), null));
		steps.add(() -> pick("open", open("text/plain"), new String[] {a}));
		steps.add(() -> pick("multiple", open("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"text/plain", "image/png"})
		                                     .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true),
		                     new String[] {a, b}));
		steps.add(() -> pick("get-content", new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), new String[] {a}));
		steps.add(() -> pick("create", new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain")
		                                   .putExtra(Intent.EXTRA_TITLE, "made.txt"),
		                     new String[] {made}));
		steps.add(() -> pick("cancel", open("*/*"), new String[0]));
		steps.add(() -> pick("tree", new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), null));
		// startActivity asks for no result: nobody gets a grant
		steps.add(() -> {
			Intent intent = open("*/*");
			log("no-caller " + resolved(intent));
			activity.startActivity(intent);
			answer("no-caller", new String[] {b});
			handler.postDelayed(() -> {
				try {
					log("no-caller-after " + hostCalls());
				} catch (IOException e) {
					throw new RuntimeException(e);
				}
				advance();
			}, 200);
		});
		steps.add(() -> {
			RecreateActivity.answer = new String[] {b};
			activity.startActivity(new Intent().setComponent(new ComponentName(activity, RecreateActivity.class)));
		});
		steps.add(() -> media("media", 0, new String[] {media}));
		steps.add(() -> media("media-cancel", 1100, new String[0]));
		advance();
	}
}
