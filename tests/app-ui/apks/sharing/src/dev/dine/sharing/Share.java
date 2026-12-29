// SPDX-License-Identifier: MIT
package dev.dine.sharing;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Handler;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;

/* The share section: SEND and SEND_MULTIPLE through resolution, on the machine's shell, then on a
 * test shell that shares, which logs what the host would get: the text, the subject and each file's
 * path, type and name. */
class Share extends Section {
	static final String OWN_TYPE = "application/x-dine-shell";

	Share(Activity activity, Handler handler, Runnable next) {
		super("share", activity, handler, next);
	}

	private static Intent send(String type, String text) {
		Intent send = new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, text);
		return type != null ? send.setType(type) : send;
	}

	private static Intent stream(String type, Uri uri) {
		return new Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri);
	}

	// every entry a start may take, in resolution's order
	private String all(Intent intent) {
		StringBuilder names = new StringBuilder();
		for (ResolveInfo info : activity.getPackageManager().queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY))
			names.append(names.length() > 0 ? "," : "").append(info.activityInfo.packageName).append('/').append(info.activityInfo.name);
		return names.toString();
	}

	@Override
	void run() {
		try (OutputStream out = new FileOutputStream(new File(activity.getFilesDir(), "raw"))) {
			out.write("raw".getBytes());
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
		// the machine's: headless shares nothing; elsewhere nothing starts, the answer only shows
		steps.add(() -> {
			Intent text = send("text/plain", "dine text");
			if (resolved(text).equals("null"))
				start("machine", text, false);
			else {
				log("machine " + resolved(text));
				advance();
			}
		});
		steps.add(() -> {
			takeShell();
			ATLTestHooks.shellShares(true);
			advance();
		});
		steps.add(() -> start("text", send("text/plain", "dine text\nline two").putExtra(Intent.EXTRA_SUBJECT, "dine subject"), false));
		steps.add(() -> start("file", stream("text/plain", Files.uri("note.txt")), false));
		steps.add(() -> start("pipe", stream("text/plain", Files.uri("pipe.txt")), false));
		steps.add(() -> {
			ArrayList<Uri> streams = new ArrayList<>();
			streams.add(Files.uri("pipe.txt"));
			streams.add(Files.uri("raw"));
			streams.add(Files.uri("nope.txt"));
			streams.add(Files.uri("two/pipe.txt"));
			start("multiple", new Intent(Intent.ACTION_SEND_MULTIPLE).setType("text/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, streams), false);
		});
		steps.add(() -> start("typed-raw", stream("application/octet-stream", Files.uri("raw")), false));
		steps.add(() -> {
			Intent own = send(OWN_TYPE, "own");
			log("own-target-all " + all(own));
			start("own-target", own, false);
		});
		steps.add(() -> start("untyped", send(null, "untyped"), false));
		steps.add(() -> start("chooser", Intent.createChooser(send("text/plain", "chosen"), "dine"), false));
		advance();
	}
}
